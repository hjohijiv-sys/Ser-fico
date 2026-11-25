package com.serafico.orchestrator;

import android.app.Activity;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.WindowManager;
import android.view.ViewGroup;
import android.widget.ArrayAdapter;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.Spinner;
import android.widget.TextView;
import android.widget.Toast;
import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.appcompat.app.AppCompatActivity;
import androidx.dynamicanimation.animation.DynamicAnimation;
import androidx.dynamicanimation.animation.SpringAnimation;

/** Adds a display name, format and existing .log file. */
public class AddScriptActivity extends AppCompatActivity {
    public static final String EXTRA_RESULT_NAME = "result_name";
    public static final String EXTRA_RESULT_LOG_URI = "result_log_uri";
    public static final String EXTRA_RESULT_FORMAT = "result_format";
    public static final String EXTRA_EDIT_ID = "edit_id";
    public static final String EXTRA_INITIAL_NAME = "initial_name";
    public static final String EXTRA_INITIAL_URI = "initial_uri";
    public static final String EXTRA_INITIAL_FORMAT = "initial_format";
    public static final String EXTRA_MOTION_ORIGIN_X = "motion_origin_x";
    public static final String EXTRA_MOTION_ORIGIN_Y = "motion_origin_y";
    private EditText inputName;
    private TextView selectedFile;
    private Spinner spinnerFormat;
    private Uri selectedUri;
    private boolean finishing;

    private final ActivityResultLauncher<Intent> filePicker =
        registerForActivityResult(new ActivityResultContracts.StartActivityForResult(), result -> {
            if (result.getResultCode() != Activity.RESULT_OK || result.getData() == null) return;
            Uri uri = result.getData().getData();
            if (uri == null) return;
            String name = LogTailer.displayName(this, uri);
            if (name == null || !name.toLowerCase().endsWith(".log")) {
                Toast.makeText(this, R.string.error_log_file, Toast.LENGTH_SHORT).show();
                return;
            }
            int flags = result.getData().getFlags() & (Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_WRITE_URI_PERMISSION);
            try { getContentResolver().takePersistableUriPermission(uri, flags); }
            catch (Exception ignored) {}
            selectedUri = uri;
            selectedFile.setText(name);
        });

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        setContentView(R.layout.activity_add_script);
        inputName = findViewById(R.id.input_name);
        selectedFile = findViewById(R.id.selected_file);
        spinnerFormat = findViewById(R.id.spinner_format);
        String[] formatLabels = getResources().getStringArray(R.array.log_formats);
        int[] formatIcons = {
            R.drawable.ic_format_txt,
            R.drawable.ic_format_code,
            R.drawable.ic_format_html,
            R.drawable.ic_format_markdown,
            R.drawable.ic_format_json
        };
        FormatAdapter formats = new FormatAdapter(formatLabels, formatIcons);
        spinnerFormat.setAdapter(formats);
        spinnerFormat.setOnTouchListener((view, event) -> {
            if (event.getAction() == android.view.MotionEvent.ACTION_UP) {
                ElasticFormatPopup.show(this, spinnerFormat, spinnerFormat::setSelection);
            }
            return true;
        });
        spinnerFormat.setOnKeyListener((view, keyCode, event) -> {
            if (event.getAction() == android.view.KeyEvent.ACTION_UP &&
                (keyCode == android.view.KeyEvent.KEYCODE_ENTER || keyCode == android.view.KeyEvent.KEYCODE_DPAD_CENTER)) {
                ElasticFormatPopup.show(this, spinnerFormat, spinnerFormat::setSelection);
                return true;
            }
            return false;
        });

        String editId = getIntent().getStringExtra(EXTRA_EDIT_ID);
        if (editId != null) {
            inputName.setText(getIntent().getStringExtra(EXTRA_INITIAL_NAME));
            String uri = getIntent().getStringExtra(EXTRA_INITIAL_URI);
            if (uri != null) {
                selectedUri = Uri.parse(uri);
                selectedFile.setText(LogTailer.displayName(this, selectedUri));
            }
            String currentFormat = getIntent().getStringExtra(EXTRA_INITIAL_FORMAT);
            String[] currentValues = {LogFormat.PLAIN, LogFormat.ANSI, LogFormat.HTML, LogFormat.MARKDOWN, LogFormat.JSON};
            for (int i = 0; i < currentValues.length; i++) {
                if (currentValues[i].equals(currentFormat)) { spinnerFormat.setSelection(i); break; }
            }
            ((TextView) findViewById(R.id.text_screen_title)).setText(R.string.edit_log_title);
            ((TextView) findViewById(R.id.button_save_label)).setText(R.string.save_changes);
            findViewById(R.id.text_edit_permission_hint).setVisibility(View.VISIBLE);
        }

        findViewById(R.id.button_close).setOnClickListener(v -> finish());
        findViewById(R.id.button_pick).setOnClickListener(v -> {
            Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT);
            intent.addCategory(Intent.CATEGORY_OPENABLE);
            intent.setType("*/*");
            intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_WRITE_URI_PERMISSION | Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION);
            filePicker.launch(intent);
        });
        findViewById(R.id.button_save).setOnClickListener(v -> save());

        ElasticModalFrameLayout modalRoot = findViewById(R.id.elastic_modal_root);
        int originX = getIntent().getIntExtra(EXTRA_MOTION_ORIGIN_X, -1);
        int originY = getIntent().getIntExtra(EXTRA_MOTION_ORIGIN_Y, -1);
        modalRoot.post(() -> modalRoot.enterFromScreenPoint(originX, originY));
    }

    private class FormatAdapter extends ArrayAdapter<String> {
        private final String[] labels;
        private final int[] icons;

        FormatAdapter(String[] labels, int[] icons) {
            super(AddScriptActivity.this, 0, labels);
            this.labels = labels;
            this.icons = icons;
        }

        @Override public View getView(int position, View convertView, ViewGroup parent) {
            return makeRow(position, parent, R.layout.spinner_format_item, false);
        }

        @Override public View getDropDownView(int position, View convertView, ViewGroup parent) {
            return makeRow(position, parent, R.layout.spinner_format_dropdown, true);
        }

        private View makeRow(int position, ViewGroup parent, int layout, boolean dropdown) {
            View row = LayoutInflater.from(AddScriptActivity.this).inflate(layout, parent, false);
            TextView label = row.findViewById(R.id.format_label);
            ImageView icon = row.findViewById(R.id.format_icon);
            ImageView check = row.findViewById(R.id.format_check);
            View option = row.findViewById(R.id.format_option_container);
            View divider = row.findViewById(R.id.format_divider);
            boolean selected = dropdown && position == spinnerFormat.getSelectedItemPosition();
            label.setText(labels[position]);
            label.setTextColor(androidx.core.content.ContextCompat.getColor(
                AddScriptActivity.this, selected ? R.color.home_accent_amber : R.color.home_text_primary));
            label.setTextSize(android.util.TypedValue.COMPLEX_UNIT_DIP, 13f);
            label.setTypeface(androidx.core.content.res.ResourcesCompat.getFont(
                AddScriptActivity.this, selected ? R.font.jetbrains_mono_semibold : R.font.jetbrains_mono));
            TextView badge = row.findViewById(R.id.format_badge);
            if (badge != null) {
                String[] badges = {"TXT", "</>", "HTML", "M↓", "JSON"};
                badge.setText(badges[position]);
                badge.setTextColor(androidx.core.content.ContextCompat.getColor(
                    AddScriptActivity.this, selected ? R.color.home_accent_amber : R.color.home_text_muted));
                badge.setSelected(selected);
            }
            icon.setImageResource(icons[position]);
            option.setActivated(false);
            check.setVisibility(!dropdown || selected ? View.VISIBLE : View.GONE);
            check.setImageResource(dropdown ? R.drawable.ic_check_selected : R.drawable.ic_chevron_down);
            divider.setVisibility(dropdown && position < labels.length - 1 ? View.VISIBLE : View.GONE);
            return row;
        }
    }

    private void animateDropdownRow(View row, int position) {
        row.setAlpha(0f);
        row.setTranslationY(dp(9));
        row.postDelayed(() -> {
            if (!row.isAttachedToWindow() || !ElasticModalFrameLayout.isMotionEnabled()) {
                row.setAlpha(1f);
                row.setTranslationY(0f);
                return;
            }
            SpringAnimation alpha = new SpringAnimation(row, DynamicAnimation.ALPHA, 1f);
            alpha.setStartValue(0f);
            alpha.getSpring().setStiffness(650f).setDampingRatio(0.82f);
            alpha.start();

            SpringAnimation lift = new SpringAnimation(row, DynamicAnimation.TRANSLATION_Y, 0f);
            lift.setStartValue(dp(9));
            lift.getSpring().setStiffness(520f).setDampingRatio(0.72f);
            lift.start();
        }, position * 22L);
    }

    private float dp(float value) {
        return value * getResources().getDisplayMetrics().density;
    }

    @Override public void finish() {
        if (finishing) return;
        finishing = true;
        // Let touches reach MainActivity while the sheet is visually closing.
        if (getWindow() != null) {
            getWindow().addFlags(WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE);
        }
        ElasticModalFrameLayout modalRoot = findViewById(R.id.elastic_modal_root);
        if (modalRoot == null || !ElasticModalFrameLayout.isMotionEnabled()) {
            super.finish();
            overridePendingTransition(0, 0);
            return;
        }
        // Reveal the home screen while the sheet descends, rather than after it.
        MainActivity.beginReturnTransition();
        modalRoot.exit(() -> {
            super.finish();
            overridePendingTransition(0, 0);
        });
    }

    private void save() {
        String name = inputName.getText().toString().trim();
        if (name.isEmpty()) { Toast.makeText(this, R.string.error_name_required, Toast.LENGTH_SHORT).show(); return; }
        if (selectedUri == null) { Toast.makeText(this, R.string.error_file_required, Toast.LENGTH_SHORT).show(); return; }
        String[] values = {LogFormat.PLAIN, LogFormat.ANSI, LogFormat.HTML, LogFormat.MARKDOWN, LogFormat.JSON};
        Intent data = new Intent();
        data.putExtra(EXTRA_RESULT_NAME, name);
        data.putExtra(EXTRA_RESULT_LOG_URI, selectedUri.toString());
        data.putExtra(EXTRA_RESULT_FORMAT, values[spinnerFormat.getSelectedItemPosition()]);
        String editId = getIntent().getStringExtra(EXTRA_EDIT_ID);
        if (editId != null) data.putExtra(EXTRA_EDIT_ID, editId);
        setResult(RESULT_OK, data);
        finish();
    }
}
