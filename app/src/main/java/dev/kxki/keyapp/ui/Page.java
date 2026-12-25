package dev.kxki.keyapp.ui;

import android.content.Context;
import android.os.Build;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.style.TextAppearanceSpan;
import android.view.View;
import android.view.ViewGroup.LayoutParams;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.RadioButton;
import android.widget.RadioGroup;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.Switch;
import android.widget.TextView;

import java.util.function.Consumer;
import java.util.function.IntConsumer;

import dev.kxki.keyapp.R;
import dev.kxki.keyapp.keyboard.KeyboardGeometry;

/**
 * One screen of the app, built from top to bottom: a title, then cards of rows
 * under section labels. Only the structure is here; the looks are in styles.xml.
 */
public final class Page {
    /** Wider windows (landscape, tablets) keep the text at a readable width. */
    private static final int MAX_WIDTH_DP = 600;
    private static final int MARGIN_DP = 16;
    private static final int GAP_DP = 12;

    private final Context context;
    private final ScrollView scroll;
    private final LinearLayout column;
    /** Takes the rows. */
    private LinearLayout card;

    public Page(Context context) {
        this.context = context;
        column = new LinearLayout(context);
        column.setOrientation(LinearLayout.VERTICAL);
        int room = context.getResources().getConfiguration().screenWidthDp;
        int side = dp(Math.max(MARGIN_DP, (room - MAX_WIDTH_DP) / 2));
        column.setPadding(side, dp(28), side, dp(32));
        scroll = new ScrollView(context);
        scroll.setFitsSystemWindows(true); // apps draw under the system bars since Android 15
        scroll.addView(column);
    }

    /** The whole screen, for {@code setContentView}. */
    public View view() { return scroll; }

    public void title(int title, int subtitle) {
        TextView heading = text(R.style.Text_Title);
        heading.setText(title);
        markHeading(heading);
        column.addView(heading);
        note(subtitle).setPaddingRelative(dp(4), 0, dp(4), dp(GAP_DP));
    }

    /** Quiet text outside of the cards. */
    public TextView note(int text) {
        TextView note = text(R.style.Text_Quiet);
        if (text != 0) note.setText(text);
        column.addView(note, spaced(6));
        return note;
    }

    /** Label of the next card; the returned view can be given another text. */
    public TextView section(int label) {
        TextView section = text(R.style.Text_Section);
        if (label != 0) section.setText(label);
        markHeading(section);
        column.addView(section);
        startCard(0);
        return section;
    }

    /** A card without a label. */
    public void card() { startCard(GAP_DP); }

    private void startCard(int marginTopDp) {
        card = new LinearLayout(context, null, 0, R.style.Card);
        card.setClipToOutline(true); // as a style attribute only since Android 12
        column.addView(card, spaced(marginTopDp));
    }

    public void clearCard() { card.removeAllViews(); }

    /** Adds something of its own to the card. */
    public void row(View view) { card.addView(view); }

    /** A row that opens another screen. */
    public Button link(int label, View.OnClickListener onClick) {
        return clickable(R.style.Row_Link, label, onClick);
    }

    /** A row whose action loses data. */
    public Button danger(int label, View.OnClickListener onClick) {
        return clickable(R.style.Row_Danger, label, onClick);
    }

    private Button clickable(int style, int label, View.OnClickListener onClick) {
        Button row = new Button(context, null, 0, style);
        row.setText(label);
        row.setOnClickListener(onClick);
        card.addView(row, new LinearLayout.LayoutParams(
                LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT));
        return row;
    }

    /** A row that only says something. */
    public TextView info(int text) {
        TextView row = text(R.style.Row_Info);
        row.setText(text);
        card.addView(row);
        return row;
    }

    public void toggle(int label, int summary, boolean on, Consumer<Boolean> onChange) {
        Switch toggle = new Switch(context, null, 0, R.style.Row_Switch);
        setText(toggle, label, summary);
        toggle.setChecked(on);
        toggle.setOnCheckedChangeListener((button, checked) -> onChange.accept(checked));
        card.addView(toggle);
    }

    /** A few short options side by side. */
    public <T> void choice(int label, int summary, int[] optionLabels, T[] values, T current,
            Consumer<T> onChange) {
        LinearLayout row = new LinearLayout(context);
        row.setOrientation(LinearLayout.VERTICAL);
        row.setPadding(dp(20), dp(16), dp(20), dp(20));
        TextView title = text(R.style.Text);
        setText(title, label, summary);
        row.addView(title);

        RadioGroup options = new RadioGroup(context);
        options.setOrientation(RadioGroup.HORIZONTAL);
        options.setBackgroundResource(R.drawable.segments);
        options.setContentDescription(context.getString(label));
        for (int i = 0; i < values.length; i++) {
            RadioButton option = new RadioButton(context, null, 0, R.style.Segment);
            option.setId(View.generateViewId());
            option.setText(optionLabels[i]);
            T value = values[i];
            options.addView(option, new RadioGroup.LayoutParams(0, LayoutParams.MATCH_PARENT, 1f));
            if (value == current) options.check(option.getId());
            option.setOnCheckedChangeListener((button, checked) -> {
                if (checked) onChange.accept(value);
            });
        }
        row.addView(options, spaced(GAP_DP));
        card.addView(row);
    }

    /** @param valueFormat how the number is written, such as "%1$d dp" */
    public void slider(int label, int valueFormat, int current, int minimum, int maximum,
            IntConsumer onChange) {
        LinearLayout row = new LinearLayout(context);
        row.setOrientation(LinearLayout.VERTICAL);
        row.setPadding(0, dp(16), 0, dp(4));

        LinearLayout heading = new LinearLayout(context);
        heading.setPadding(dp(20), 0, dp(20), 0);
        // The slider itself says both.
        heading.setImportantForAccessibility(
                View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
        TextView title = text(R.style.Text);
        title.setText(label);
        heading.addView(title, new LinearLayout.LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f));
        TextView number = text(R.style.Text_Value);
        heading.addView(number);
        row.addView(heading);

        SeekBar slider = new SeekBar(context, null, 0, R.style.Slider);
        slider.setMin(minimum);
        slider.setMax(maximum);
        slider.setProgress(current);
        showValue(slider, number, label, valueFormat);
        slider.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar seekBar, int value, boolean fromUser) {
                showValue(seekBar, number, label, valueFormat);
                onChange.accept(value);
            }

            @Override public void onStartTrackingTouch(SeekBar seekBar) {}
            @Override public void onStopTrackingTouch(SeekBar seekBar) {}
        });
        row.addView(slider, new LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, dp(48)));
        card.addView(row);
    }

    private void showValue(SeekBar slider, TextView number, int label, int valueFormat) {
        String value = context.getString(valueFormat, slider.getProgress());
        number.setText(value);
        slider.setContentDescription(context.getString(
                R.string.slider_description, context.getString(label), value));
    }

    public EditText field(int hint) {
        EditText field = new EditText(context, null, 0, R.style.Field);
        field.setId(hint); // without one its text is lost when the screen rotates
        field.setHint(hint);
        column.addView(field, spaced(GAP_DP));
        return field;
    }

    /** The main action of the screen. */
    public void button(int label, View.OnClickListener onClick) {
        column.addView(primary(context, label, onClick), spaced(20));
    }

    public static Button primary(Context context, int label, View.OnClickListener onClick) {
        return button(context, R.style.Button_Primary, label, onClick);
    }

    public static Button quiet(Context context, int label, View.OnClickListener onClick) {
        return button(context, R.style.Button_Quiet, label, onClick);
    }

    private static Button button(
            Context context, int style, int label, View.OnClickListener onClick) {
        Button button = new Button(context, null, 0, style);
        button.setText(label);
        button.setOnClickListener(onClick);
        return button;
    }

    /** @param summary smaller second line, or 0 */
    private void setText(TextView view, int label, int summary) {
        setText(view, label, summary == 0 ? null : context.getString(summary));
    }

    public static void setText(TextView view, int label, CharSequence summary) {
        Context context = view.getContext();
        if (summary == null) {
            view.setText(label);
            return;
        }
        SpannableStringBuilder text = new SpannableStringBuilder(context.getString(label));
        int start = text.append('\n').length();
        text.append(summary).setSpan(new TextAppearanceSpan(context, R.style.Summary),
                start, text.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        view.setText(text);
    }

    private TextView text(int style) { return new TextView(context, null, 0, style); }

    private static void markHeading(View view) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) view.setAccessibilityHeading(true);
    }

    private LinearLayout.LayoutParams spaced(int marginTopDp) {
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
                LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT);
        params.topMargin = dp(marginTopDp);
        return params;
    }

    private int dp(int value) {
        return KeyboardGeometry.dpToPx(value, context.getResources().getDisplayMetrics().density);
    }
}
