/*
 * Chooses between Mozc's conversions with the character model of Mitsume v1 nano.
 *
 * The model is a causal transformer over characters: 6 layers of 512, 8 query heads on 2
 * key/value heads, two attention blocks shared by turns, and embeddings that are also the output
 * layer. Weights are 8-bit with one scale per row, activations 8-bit with one scale per vector.
 *
 * Text is kept as a tree of characters. What was computed for a character stays valid for
 * everything that starts the same way, so another key costs only the characters it adds.
 *
 * One thread uses a ranker. ranker_expect may be called from any thread.
 */
#include <arm_neon.h>
#include <jni.h>
#include <math.h>
#include <stdatomic.h>
#include <stdbool.h>
#include <stdint.h>
#include <stdlib.h>
#include <string.h>
#include <sys/auxv.h>
#include <sys/mman.h>
#include <unistd.h>

enum {
    WIDTH = 512, LAYERS = 6, HEADS = 8, KV_HEADS = 2, HEAD_WIDTH = 64, KV_WIDTH = KV_HEADS * HEAD_WIDTH,
    QKV = WIDTH + 2 * KV_WIDTH, FFN_MAX = 640,
    VOCABULARY = 7459, COMMON = 3072, RARE = VOCABULARY - COMMON, RARE_WIDTH = 64,
    UNKNOWN = 1, BEGIN = 2, SEPARATOR = 3, END = 4, FIRST_CHARACTER = 5,
    NODES = 2048, POSITIONS = 256, BATCH = 32, SUM_BATCH = 8,
    PHRASES = 32, OPTIONS = 10, OPTION_LENGTH = 47, CONTEXT = 40, BEAM = 6, HYPOTHESES = (BEAM + 1) * OPTIONS,
};
static const int FFN[LAYERS] = {640, 640, 576, 640, 640, 640};
static const char MAGIC[] = {'K', 'A', 'M', 'I', 'T', 'S', 'U', '1'};

/* Tuned on half of the test sentences and checked on the other half; see KAI-16 in the roadmap. */
static const float NOT_MOZCS_CHOICE = 2, PER_RANK = 0.3f, END_WEIGHT = 0.5f;
static const float START_MARGIN = 7, BEAM_MARGIN = 6, LONE_PHRASE_MARGIN = 0.5f;

typedef struct { int rows, columns; const float *scale; const int8_t *weights; } matrix;
typedef struct { int parent, token, position, child, sibling; float total; bool evaluated, summed; } node;
typedef struct { int count, length[OPTIONS], tokens[OPTIONS][OPTION_LENGTH]; float cost[OPTIONS]; } phrase;
typedef struct { int node; float score; bool mozcs; uint8_t choice[PHRASES]; } hypothesis;

typedef struct {
    void *mapping; size_t mapped;
    matrix common, rare, qkv[2], out[2], gate[LAYERS], up[LAYERS], down[LAYERS];
    const float *norm, *norms[LAYERS][2], *rare_projection; /* [RARE_WIDTH][WIDTH] */
    uint16_t ids[0x10000];
    float cosine[POSITIONS][HEAD_WIDTH / 2], sine[POSITIONS][HEAD_WIDTH / 2];

    int count; bool full;
    node nodes[NODES];
    float16_t keys[NODES][LAYERS][KV_WIDTH], values[NODES][LAYERS][KV_WIDTH];
    int8_t hidden[NODES][WIDTH], hidden_rare[NODES][RARE_WIDTH];
    float hidden_scale[NODES], hidden_rare_scale[NODES];

    float x[BATCH][WIDTH], h[BATCH][WIDTH], q[BATCH * QKV], y[BATCH * WIDTH], g[BATCH * FFN_MAX], u[BATCH * FFN_MAX];
    float sum_common[SUM_BATCH * COMMON], sum_rare[SUM_BATCH * RARE];
    int8_t quantized[BATCH][FFN_MAX]; float quantized_scale[BATCH];
    bool wanted[NODES];
    phrase phrases[PHRASES];
    hypothesis beam[BEAM + 1], next[HYPOTHESES];
} ranker;

/* The request whose answer is still of use; work for any other stops. */
static atomic_int expected;

/* ------------------------------------------------------------------------------- arithmetic */

/* Products of four consecutive rows with one vector. Widths are multiples of 64. */
__attribute__((target("dotprod")))
static void dot4_fast(const int8_t *w, int n, const int8_t *x, int32_t *out) {
    int32x4_t a = vdupq_n_s32(0), b = a, c = a, d = a;
    for (int i = 0; i < n; i += 16) {
        int8x16_t v = vld1q_s8(x + i);
        a = vdotq_s32(a, vld1q_s8(w + i), v);
        b = vdotq_s32(b, vld1q_s8(w + n + i), v);
        c = vdotq_s32(c, vld1q_s8(w + 2 * n + i), v);
        d = vdotq_s32(d, vld1q_s8(w + 3 * n + i), v);
    }
    vst1q_s32(out, vpaddq_s32(vpaddq_s32(a, b), vpaddq_s32(c, d)));
}

static int32_t dot1(const int8_t *w, int n, const int8_t *x) {
    int32x4_t s = vdupq_n_s32(0);
    for (int i = 0; i < n; i += 16) {
        int8x16_t a = vld1q_s8(w + i), b = vld1q_s8(x + i);
        s = vpadalq_s16(s, vmull_s8(vget_low_s8(a), vget_low_s8(b)));
        s = vpadalq_s16(s, vmull_high_s8(a, b));
    }
    return vaddvq_s32(s);
}

static void dot4_plain(const int8_t *w, int n, const int8_t *x, int32_t *out) {
    for (int i = 0; i < 4; i++) out[i] = dot1(w + (size_t)i * n, n, x);
}

static void (*dot4)(const int8_t *, int, const int8_t *, int32_t *) = dot4_plain;

static float dot(const float *a, const float *b, int n) {
    float32x4_t s = vdupq_n_f32(0), t = s;
    for (int i = 0; i < n; i += 8) {
        s = vfmaq_f32(s, vld1q_f32(a + i), vld1q_f32(b + i));
        t = vfmaq_f32(t, vld1q_f32(a + i + 4), vld1q_f32(b + i + 4));
    }
    return vaddvq_f32(vaddq_f32(s, t));
}

static float dot_half(const float *a, const float16_t *b) {
    float32x4_t s = vdupq_n_f32(0), t = s;
    for (int i = 0; i < HEAD_WIDTH; i += 8) {
        float16x8_t v = vld1q_f16(b + i);
        s = vfmaq_f32(s, vld1q_f32(a + i), vcvt_f32_f16(vget_low_f16(v)));
        t = vfmaq_f32(t, vld1q_f32(a + i + 4), vcvt_high_f32_f16(v));
    }
    return vaddvq_f32(vaddq_f32(s, t));
}

static void add(float *a, const float *b, int n) {
    for (int i = 0; i < n; i += 4) vst1q_f32(a + i, vaddq_f32(vld1q_f32(a + i), vld1q_f32(b + i)));
}

static float32x4_t exponential(float32x4_t x) {
    x = vmaxq_f32(vminq_f32(x, vdupq_n_f32(88)), vdupq_n_f32(-87));
    float32x4_t n = vrndnq_f32(vmulq_n_f32(x, 1.44269504f));
    x = vfmsq_n_f32(vfmsq_n_f32(x, n, 0.693359375f), n, -2.12194440e-4f);
    float32x4_t p = vdupq_n_f32(1.9875691500e-4f);
    static const float C[] = {1.3981999507e-3f, 8.3334519073e-3f, 4.1665795894e-2f, 1.6666665459e-1f, 5.0000001201e-1f, 1, 1};
    for (int i = 0; i < 7; i++) p = vfmaq_f32(vdupq_n_f32(C[i]), p, x);
    return vmulq_f32(p, vreinterpretq_f32_s32(vshlq_n_s32(vaddq_s32(vcvtq_s32_f32(n), vdupq_n_s32(127)), 23)));
}

static float largest(const float *x, int n) {
    float m = x[0];
    int i = 0;
    if (n >= 4) {
        float32x4_t v = vld1q_f32(x);
        for (; i + 4 <= n; i += 4) v = vmaxq_f32(v, vld1q_f32(x + i));
        m = vmaxvq_f32(v);
    }
    for (; i < n; i++) m = fmaxf(m, x[i]);
    return m;
}

/* Sum of exp(x - shift); x is replaced by the terms. */
static float exponentials(float *x, int n, float shift) {
    float32x4_t s = vdupq_n_f32(0);
    float rest = 0;
    int i = 0;
    for (; i + 4 <= n; i += 4) {
        float32x4_t e = exponential(vsubq_f32(vld1q_f32(x + i), vdupq_n_f32(shift)));
        vst1q_f32(x + i, e);
        s = vaddq_f32(s, e);
    }
    for (; i < n; i++) rest += x[i] = expf(x[i] - shift);
    return vaddvq_f32(s) + rest;
}

static void normalize(const float *x, const float *weight, float *out) {
    float f = 1 / sqrtf(dot(x, x, WIDTH) / WIDTH + 1e-6f);
    for (int i = 0; i < WIDTH; i += 4) vst1q_f32(out + i, vmulq_f32(vmulq_n_f32(vld1q_f32(x + i), f), vld1q_f32(weight + i)));
}

static float quantize(const float *x, int n, int8_t *out) {
    float32x4_t m = vdupq_n_f32(0);
    for (int i = 0; i < n; i += 4) m = vmaxq_f32(m, vabsq_f32(vld1q_f32(x + i)));
    float most = vmaxvq_f32(m), f = most > 0 ? 127 / most : 0;
    for (int i = 0; i < n; i += 8) {
        int16x4_t a = vqmovn_s32(vcvtnq_s32_f32(vmulq_n_f32(vld1q_f32(x + i), f)));
        int16x4_t b = vqmovn_s32(vcvtnq_s32_f32(vmulq_n_f32(vld1q_f32(x + i + 4), f)));
        vst1_s8(out + i, vqmovn_s16(vcombine_s16(a, b)));
    }
    return most / 127;
}

/* out[k][row] for n quantized vectors that lie stride apart. */
static void product(const matrix *m, const int8_t *x, int stride, const float *scale, int n, float *out) {
    int i = 0;
    for (; i + 4 <= m->rows; i += 4) {
        for (int k = 0; k < n; k++) {
            int32_t s[4];
            dot4(m->weights + (size_t)i * m->columns, m->columns, x + (size_t)k * stride, s);
            vst1q_f32(out + (size_t)k * m->rows + i, vmulq_n_f32(vmulq_f32(vcvtq_f32_s32(vld1q_s32(s)), vld1q_f32(m->scale + i)), scale[k]));
        }
    }
    for (; i < m->rows; i++) {
        for (int k = 0; k < n; k++) out[(size_t)k * m->rows + i] = m->scale[i] * scale[k] * dot1(m->weights + (size_t)i * m->columns, m->columns, x + (size_t)k * stride);
    }
}

static void multiply(ranker *r, const matrix *m, const float *x, int n, float *out) {
    for (int k = 0; k < n; k++) r->quantized_scale[k] = quantize(x + (size_t)k * m->columns, m->columns, r->quantized[k]);
    product(m, r->quantized[0], FFN_MAX, r->quantized_scale, n, out);
}

/* ------------------------------------------------------------------------------ the text tree */

static void forget(ranker *r) {
    r->nodes[0] = (node){.parent = -1, .token = BEGIN, .child = -1, .sibling = -1};
    r->count = 1;
}

/* The node for token after parent. Without room it is the parent, and r->full is set. */
static int follow(ranker *r, int parent, int token) {
    for (int c = r->nodes[parent].child; c >= 0; c = r->nodes[c].sibling) if (r->nodes[c].token == token) return c;
    if (r->count == NODES || r->nodes[parent].position + 1 == POSITIONS) { r->full = true; return parent; }
    int c = r->count++;
    r->nodes[c] = (node){.parent = parent, .token = token, .position = r->nodes[parent].position + 1, .child = -1, .sibling = r->nodes[parent].child};
    return r->nodes[parent].child = c;
}

static void embed(const ranker *r, int token, float *x) {
    if (token < COMMON) {
        const int8_t *w = r->common.weights + (size_t)token * WIDTH;
        for (int i = 0; i < WIDTH; i++) x[i] = w[i] * r->common.scale[token];
        return;
    }
    const int8_t *w = r->rare.weights + (size_t)(token - COMMON) * RARE_WIDTH;
    memset(x, 0, sizeof(float) * WIDTH);
    for (int t = 0; t < RARE_WIDTH; t++) {
        float f = w[t] * r->rare.scale[token - COMMON];
        for (int i = 0; i < WIDTH; i++) x[i] += f * r->rare_projection[t * WIDTH + i];
    }
}

static void rotate(const ranker *r, float *x, int position) {
    const float *c = r->cosine[position], *s = r->sine[position];
    for (int i = 0; i < HEAD_WIDTH / 2; i++) {
        float a = x[i], b = x[i + HEAD_WIDTH / 2];
        x[i] = a * c[i] - b * s[i];
        x[i + HEAD_WIDTH / 2] = a * s[i] + b * c[i];
    }
}

static void attend(const ranker *r, int id, int layer, const float *query, float *out) {
    int length = r->nodes[id].position + 1, path[POSITIONS];
    for (int i = id, j = length; j-- > 0; i = r->nodes[i].parent) path[j] = i;
    memset(out, 0, sizeof(float) * WIDTH);
    for (int head = 0; head < HEADS; head++) {
        int shared = head / (HEADS / KV_HEADS) * HEAD_WIDTH;
        float weight[POSITIONS], *o = out + head * HEAD_WIDTH;
        for (int j = 0; j < length; j++) weight[j] = dot_half(query + head * HEAD_WIDTH, r->keys[path[j]][layer] + shared) / 8;
        float sum = exponentials(weight, length, largest(weight, length));
        for (int j = 0; j < length; j++) {
            const float16_t *v = r->values[path[j]][layer] + shared;
            float f = weight[j] / sum;
            for (int i = 0; i < HEAD_WIDTH; i += 8) {
                float16x8_t half = vld1q_f16(v + i);
                vst1q_f32(o + i, vfmaq_n_f32(vld1q_f32(o + i), vcvt_f32_f16(vget_low_f16(half)), f));
                vst1q_f32(o + i + 4, vfmaq_n_f32(vld1q_f32(o + i + 4), vcvt_high_f32_f16(half), f));
            }
        }
    }
}

/* Runs the model for n nodes. Whatever precedes one of them is evaluated or in ids too. */
static void evaluate(ranker *r, const int *ids, int n) {
    for (int k = 0; k < n; k++) embed(r, r->nodes[ids[k]].token, r->x[k]);
    for (int layer = 0; layer < LAYERS; layer++) {
        for (int k = 0; k < n; k++) normalize(r->x[k], r->norms[layer][0], r->h[k]);
        multiply(r, &r->qkv[layer % 2], r->h[0], n, r->q);
        for (int k = 0; k < n; k++) {
            float *row = r->q + (size_t)k * QKV;
            for (int head = 0; head < HEADS + KV_HEADS; head++) rotate(r, row + head * HEAD_WIDTH, r->nodes[ids[k]].position);
            for (int i = 0; i < KV_WIDTH; i += 4) {
                vst1_f16(r->keys[ids[k]][layer] + i, vcvt_f16_f32(vld1q_f32(row + WIDTH + i)));
                vst1_f16(r->values[ids[k]][layer] + i, vcvt_f16_f32(vld1q_f32(row + WIDTH + KV_WIDTH + i)));
            }
        }
        for (int k = 0; k < n; k++) attend(r, ids[k], layer, r->q + (size_t)k * QKV, r->h[k]);
        multiply(r, &r->out[layer % 2], r->h[0], n, r->y);
        add(r->x[0], r->y, n * WIDTH);

        for (int k = 0; k < n; k++) normalize(r->x[k], r->norms[layer][1], r->h[k]);
        multiply(r, &r->gate[layer], r->h[0], n, r->g);
        multiply(r, &r->up[layer], r->h[0], n, r->u);
        for (int i = 0; i < n * FFN[layer]; i += 4) {
            float32x4_t g = vld1q_f32(r->g + i), one = vdupq_n_f32(1);
            float32x4_t open = vdivq_f32(g, vaddq_f32(one, exponential(vnegq_f32(g))));
            vst1q_f32(r->g + i, vmulq_f32(open, vld1q_f32(r->u + i)));
        }
        multiply(r, &r->down[layer], r->g, n, r->y);
        add(r->x[0], r->y, n * WIDTH);
    }
    for (int k = 0; k < n; k++) {
        int id = ids[k];
        float rare[RARE_WIDTH];
        normalize(r->x[k], r->norm, r->h[k]);
        for (int t = 0; t < RARE_WIDTH; t++) rare[t] = dot(r->rare_projection + t * WIDTH, r->h[k], WIDTH);
        r->hidden_scale[id] = quantize(r->h[k], WIDTH, r->hidden[id]);
        r->hidden_rare_scale[id] = quantize(rare, RARE_WIDTH, r->hidden_rare[id]);
        r->nodes[id].evaluated = true;
    }
}

/* Makes sure that log_probability works for these nodes; false when the answer is no longer wanted. */
static bool prepare(ranker *r, int ticket, const int *ids, int n) {
    if (r->full) return false;
    int batch[BATCH], size = 0, last = 0;
    for (int k = 0; k < n; k++) {
        for (int i = ids[k]; i >= 0 && !r->nodes[i].evaluated && !r->wanted[i]; i = r->nodes[i].parent) r->wanted[i] = true;
        if (ids[k] > last) last = ids[k];
    }
    bool stopped = false; /* a node is always younger than its parent, so this order is safe */
    for (int i = 0; i <= last; i++) {
        if (r->wanted[i]) { r->wanted[i] = false; batch[size++] = i; }
        if (size == 0 || (size < BATCH && i < last)) continue;
        stopped = stopped || atomic_load_explicit(&expected, memory_order_relaxed) != ticket;
        if (!stopped) evaluate(r, batch, size);
        size = 0;
    }
    if (stopped) return false;
    for (int k = 0; k <= n; k++) {
        if (k < n && !r->nodes[ids[k]].summed) { r->nodes[ids[k]].summed = true; batch[size++] = ids[k]; }
        if (size == 0 || (size < SUM_BATCH && k < n)) continue;
        int8_t hidden[SUM_BATCH][WIDTH], rare[SUM_BATCH][RARE_WIDTH];
        float scale[SUM_BATCH], rare_scale[SUM_BATCH];
        for (int j = 0; j < size; j++) {
            memcpy(hidden[j], r->hidden[batch[j]], WIDTH); scale[j] = r->hidden_scale[batch[j]];
            memcpy(rare[j], r->hidden_rare[batch[j]], RARE_WIDTH); rare_scale[j] = r->hidden_rare_scale[batch[j]];
        }
        product(&r->common, hidden[0], WIDTH, scale, size, r->sum_common);
        product(&r->rare, rare[0], RARE_WIDTH, rare_scale, size, r->sum_rare);
        for (int j = 0; j < size; j++) {
            float *a = r->sum_common + (size_t)j * COMMON, *b = r->sum_rare + (size_t)j * RARE;
            float most = fmaxf(largest(a, COMMON), largest(b, RARE));
            r->nodes[batch[j]].total = most + logf(exponentials(a, COMMON, most) + exponentials(b, RARE, most));
        }
        size = 0;
    }
    return true;
}

static float log_probability(const ranker *r, int id, int token) {
    float s;
    if (token < COMMON) {
        s = r->common.scale[token] * r->hidden_scale[id] * dot1(r->common.weights + (size_t)token * WIDTH, WIDTH, r->hidden[id]);
    } else {
        token -= COMMON;
        s = r->rare.scale[token] * r->hidden_rare_scale[id] * dot1(r->rare.weights + (size_t)token * RARE_WIDTH, RARE_WIDTH, r->hidden_rare[id]);
    }
    return s - r->nodes[id].total;
}

/* ---------------------------------------------------------------------------------- choosing */

static int better_first(const void *a, const void *b) {
    float x = ((const hypothesis *)a)->score, y = ((const hypothesis *)b)->score;
    return (x < y) - (x > y);
}

/*
 * Beam search over the options of every phrase. Mozc's own sentence stays in to the end, as what
 * others are measured against. Returns 1 when choice holds the answer, 0 when stopped or too long.
 */
static int choose(ranker *r, int ticket, int root, int phrases, uint8_t *choice) {
    static const uint8_t NONE[PHRASES];
    int ids[HYPOTHESES * OPTION_LENGTH], size = 1;
    r->beam[0] = (hypothesis){.node = root, .mozcs = true};
    for (int i = 0; i < phrases; i++) {
        const phrase *p = &r->phrases[i];
        int n = 0, count = 0;
        for (int b = 0; b < size; b++) ids[n++] = r->beam[b].node;
        if (!prepare(r, ticket, ids, n)) return 0;
        float best = -INFINITY;
        for (int b = 0; b < size; b++) {
            for (int j = 0; j < p->count; j++) {
                hypothesis h = r->beam[b];
                h.choice[i] = (uint8_t)j;
                h.mozcs = h.mozcs && j == 0;
                h.score += log_probability(r, h.node, p->tokens[j][0]) - p->cost[j];
                best = fmaxf(best, h.score);
                r->next[count++] = h;
            }
        }
        int kept = 0;
        for (int x = 0; x < count; x++) if (r->next[x].mozcs || r->next[x].score >= best - START_MARGIN) r->next[kept++] = r->next[x];

        n = 0;
        for (int x = 0; x < kept; x++) {
            int j = r->next[x].choice[i], id = r->next[x].node;
            for (int k = 0; k + 1 < p->length[j]; k++) ids[n++] = id = follow(r, id, p->tokens[j][k]);
        }
        if (!prepare(r, ticket, ids, n)) return 0;
        for (int x = 0; x < kept; x++) {
            int j = r->next[x].choice[i], id = follow(r, r->next[x].node, p->tokens[j][0]);
            for (int k = 1; k < p->length[j]; k++) {
                r->next[x].score += log_probability(r, id, p->tokens[j][k]);
                id = follow(r, id, p->tokens[j][k]);
            }
            r->next[x].node = id;
        }
        if (i == phrases - 1) {
            for (int x = 0; x < kept; x++) ids[x] = r->next[x].node;
            if (!prepare(r, ticket, ids, kept)) return 0;
            for (int x = 0; x < kept; x++) r->next[x].score += END_WEIGHT * log_probability(r, r->next[x].node, END);
        }
        if (r->full) return 0;
        qsort(r->next, (size_t)kept, sizeof(hypothesis), better_first);
        size = 0;
        int others = 0;
        for (int x = 0; x < kept; x++) {
            bool repeated = false;
            for (int b = 0; b < size; b++) repeated = repeated || r->beam[b].node == r->next[x].node;
            if (r->next[x].mozcs) r->beam[size++] = r->next[x];
            else if (!repeated && others < BEAM && r->next[x].score >= r->next[0].score - BEAM_MARGIN) { r->beam[size++] = r->next[x]; others++; }
        }
    }
    float mozcs = 0;
    for (int b = 0; b < size; b++) if (r->beam[b].mozcs) mozcs = r->beam[b].score;
    bool clear = r->beam[0].score - mozcs >= (phrases == 1 ? LONE_PHRASE_MARGIN : 0);
    memcpy(choice, clear ? r->beam[0].choice : NONE, (size_t)phrases);
    return 1;
}

static int token(const ranker *r, int character) {
    int id = character >= 0 && character < 0x10000 ? r->ids[character] : 0;
    return id ? id : UNKNOWN;
}

/*
 * request: context length, its characters, number of phrases, then for each phrase the number of
 * options and for each option an extra cost in 1/1000, its length and its characters. Mozc's
 * choice comes first. Returns the number of phrases, or 0 without an answer.
 */
static int rank(ranker *r, int ticket, const int32_t *request, int length, uint8_t *choice) {
    int at = 0, context[CONTEXT], size = 0;
#define NEXT(low, high) ({ if (at >= length || request[at] < (low) || request[at] > (high)) return 0; request[at++]; })
    size = NEXT(0, CONTEXT);
    for (int i = 0; i < size; i++) context[i] = token(r, NEXT(0, 0x10FFFF));
    int phrases = NEXT(1, PHRASES);
    for (int i = 0; i < phrases; i++) {
        phrase *p = &r->phrases[i];
        p->count = NEXT(1, OPTIONS);
        for (int j = 0; j < p->count; j++) {
            p->cost[j] = (float)NEXT(0, 1000000) / 1000 + (j == 0 ? 0 : NOT_MOZCS_CHOICE + PER_RANK * logf((float)j));
            p->length[j] = NEXT(1, OPTION_LENGTH);
            for (int k = 0; k < p->length[j]; k++) p->tokens[j][k] = token(r, NEXT(0, 0x10FFFF));
        }
    }
#undef NEXT
    if (at != length) return 0;
    bool fresh = r->count > NODES / 2;
    if (fresh) forget(r);
    while (true) {
        r->full = false;
        int root = 0;
        for (int i = 0; i < size; i++) root = follow(r, root, context[i]);
        root = follow(r, root, SEPARATOR);
        if (choose(r, ticket, root, phrases, choice)) return phrases;
        if (!r->full || fresh) return 0;
        forget(r); /* full of earlier text: once more with an empty tree */
        fresh = true;
    }
}

/* --------------------------------------------------------------------------------- the model */

typedef struct { const uint8_t *at, *end; } reader;

static const void *take(reader *in, size_t bytes) {
    if ((size_t)(in->end - in->at) < bytes) { in->at = in->end; return NULL; }
    const void *p = in->at;
    in->at += bytes;
    return p;
}

static void visit(ranker *r, reader *in, bool weights) {
    matrix *all[6 + 3 * LAYERS] = {&r->common, &r->rare, &r->qkv[0], &r->out[0], &r->qkv[1], &r->out[1]};
    int rows[6 + 3 * LAYERS] = {COMMON, RARE, QKV, WIDTH, QKV, WIDTH}, columns[6 + 3 * LAYERS] = {WIDTH, RARE_WIDTH, WIDTH, WIDTH, WIDTH, WIDTH};
    for (int i = 0; i < LAYERS; i++) {
        matrix *of[3] = {&r->gate[i], &r->up[i], &r->down[i]};
        for (int j = 0; j < 3; j++) { all[6 + 3 * i + j] = of[j]; rows[6 + 3 * i + j] = j < 2 ? FFN[i] : WIDTH; columns[6 + 3 * i + j] = j < 2 ? WIDTH : FFN[i]; }
    }
    for (int i = 0; i < 6 + 3 * LAYERS; i++) {
        all[i]->rows = rows[i];
        all[i]->columns = columns[i];
        if (weights) all[i]->weights = take(in, (size_t)rows[i] * columns[i]);
        else all[i]->scale = take(in, sizeof(float) * rows[i]);
    }
}

static ranker *ranker_open(int fd, int64_t offset, int64_t length) {
    long page = sysconf(_SC_PAGESIZE);
    if (offset < 0 || length <= 0 || offset % 4) return NULL;
    size_t before = (size_t)(offset % page);
    void *mapping = mmap(NULL, (size_t)length + before, PROT_READ, MAP_PRIVATE, fd, (off_t)(offset - before));
    if (mapping == MAP_FAILED) return NULL;
    ranker *r = calloc(1, sizeof(ranker));
    if (!r) { munmap(mapping, (size_t)length + before); return NULL; }
    r->mapping = mapping;
    r->mapped = (size_t)length + before;
    reader in = {(const uint8_t *)mapping + before, (const uint8_t *)mapping + before + length};
    const void *magic = take(&in, sizeof MAGIC);
    const uint32_t *characters = take(&in, sizeof(uint32_t) * (VOCABULARY - FIRST_CHARACTER));
    r->norm = take(&in, sizeof(float) * WIDTH);
    for (int i = 0; i < LAYERS; i++) for (int j = 0; j < 2; j++) r->norms[i][j] = take(&in, sizeof(float) * WIDTH);
    r->rare_projection = take(&in, sizeof(float) * RARE_WIDTH * WIDTH);
    visit(r, &in, false);
    visit(r, &in, true);
    /* A short file runs out before the last matrix, a long one has bytes left. */
    if (!r->down[LAYERS - 1].weights || in.at != in.end || memcmp(magic, MAGIC, sizeof MAGIC) != 0) {
        munmap(mapping, r->mapped);
        free(r);
        return NULL;
    }
    for (int i = 0; i < VOCABULARY - FIRST_CHARACTER; i++) {
        if (characters[i] > 0 && characters[i] < 0x10000 && !r->ids[characters[i]]) r->ids[characters[i]] = (uint16_t)(i + FIRST_CHARACTER);
    }
    for (int p = 0; p < POSITIONS; p++) {
        for (int i = 0; i < HEAD_WIDTH / 2; i++) {
            double angle = p * pow(10000, -2.0 * i / HEAD_WIDTH);
            r->cosine[p][i] = (float)cos(angle);
            r->sine[p][i] = (float)sin(angle);
        }
    }
    if (getauxval(AT_HWCAP) & (1 << 20)) dot4 = dot4_fast; /* HWCAP_ASIMDDP */
    forget(r);
    return r;
}

static void ranker_close(ranker *r) {
    if (!r) return;
    munmap(r->mapping, r->mapped);
    free(r);
}

/* -------------------------------------------------------------------------------------- Java */

#define JAVA(type, name) JNIEXPORT type JNICALL Java_dev_kxki_keyapp_rerank_MitsumeModel_##name

JAVA(jlong, open)(JNIEnv *env, jclass type, jint fd, jlong offset, jlong length) {
    (void)env; (void)type;
    return (jlong)(intptr_t)ranker_open(fd, offset, length);
}

JAVA(void, expect)(JNIEnv *env, jclass type, jint ticket) {
    (void)env; (void)type;
    atomic_store(&expected, ticket);
}

JAVA(jbyteArray, rank)(JNIEnv *env, jclass type, jlong handle, jint ticket, jintArray request) {
    (void)type;
    uint8_t choice[PHRASES];
    jsize length = (*env)->GetArrayLength(env, request);
    jint *data = (*env)->GetIntArrayElements(env, request, NULL);
    if (!data) return NULL;
    int phrases = rank((ranker *)(intptr_t)handle, ticket, data, length, choice);
    (*env)->ReleaseIntArrayElements(env, request, data, JNI_ABORT);
    if (!phrases) return NULL;
    jbyteArray result = (*env)->NewByteArray(env, phrases);
    if (result) (*env)->SetByteArrayRegion(env, result, 0, phrases, (const jbyte *)choice);
    return result;
}

JAVA(void, forget)(JNIEnv *env, jclass type, jlong handle) {
    (void)env; (void)type;
    ranker *r = (ranker *)(intptr_t)handle;
    memset(r->nodes, 0, sizeof r->nodes); /* what was typed does not stay in memory */
    forget(r);
}

JAVA(void, close)(JNIEnv *env, jclass type, jlong handle) {
    (void)env; (void)type;
    ranker_close((ranker *)(intptr_t)handle);
}
