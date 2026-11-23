package com.serafico.orchestrator;

import android.content.Intent;
import androidx.appcompat.app.AlertDialog;
import android.widget.Toast;
import android.os.Bundle;
import android.view.View;
import android.widget.TextView;
import android.widget.Button;
import android.widget.EditText;
import android.text.InputType;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.view.Gravity;
import android.util.TypedValue;
import android.graphics.Typeface;
import androidx.core.content.ContextCompat;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.appcompat.app.AppCompatActivity;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;
import java.util.ArrayList;
import java.util.List;
import java.lang.ref.WeakReference;

public class MainActivity extends AppCompatActivity implements ScriptAdapter.Listener {
    private static WeakReference<MainActivity> activeInstance = new WeakReference<>(null);
    private ScriptRepository repository;
    private final List<Script> scripts = new ArrayList<>();
    private ScriptAdapter adapter;
    private TextView textSubtitle;
    private View layoutEmpty;
    private View timeoutSection, configuredTimeoutsSection;
    private LinearLayout availableScriptsContainer, configuredTimeoutsContainer;
    private RecyclerView recyclerScripts;

    private final ActivityResultLauncher<Intent> addLogLauncher =
        registerForActivityResult(new ActivityResultContracts.StartActivityForResult(), result -> {
            if (result.getResultCode() != RESULT_OK || result.getData() == null) return;
            Intent data = result.getData();
            String name = data.getStringExtra(AddScriptActivity.EXTRA_RESULT_NAME);
            String uri = data.getStringExtra(AddScriptActivity.EXTRA_RESULT_LOG_URI);
            String format = data.getStringExtra(AddScriptActivity.EXTRA_RESULT_FORMAT);
            if (name == null || uri == null) return;
            String editId = data.getStringExtra(AddScriptActivity.EXTRA_EDIT_ID);
            if (editId != null) {
                for (int i = 0; i < scripts.size(); i++) {
                    if (editId.equals(scripts.get(i).id)) {
                        Script updated = new Script(editId, name, uri, format, scripts.get(i).inactivityTimeoutMinutes);
                        scripts.set(i, updated);
                        repository.saveAll(scripts);
                        adapter.notifyItemChanged(i);
                        refreshUi();
                        return;
                    }
                }
            }
            scripts.add(0, new Script(ScriptRepository.newId(), name, uri, format));
            repository.saveAll(scripts);
            adapter.notifyItemInserted(0);
            refreshUi();
        });

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        setContentView(R.layout.activity_main);
        activeInstance = new WeakReference<>(this);
        repository = new ScriptRepository(this);
        textSubtitle = findViewById(R.id.text_subtitle);
        layoutEmpty = findViewById(R.id.layout_empty);
        timeoutSection = findViewById(R.id.timeout_section);
        configuredTimeoutsSection = findViewById(R.id.configured_timeouts_section);
        availableScriptsContainer = findViewById(R.id.container_available_scripts);
        configuredTimeoutsContainer = findViewById(R.id.container_configured_timeouts);
        recyclerScripts = findViewById(R.id.recycler_scripts);
        RecyclerView recycler = recyclerScripts;
        recycler.setLayoutManager(new LinearLayoutManager(this));
        recycler.setNestedScrollingEnabled(false);
        adapter = new ScriptAdapter(scripts, this);
        recycler.setAdapter(adapter);
        findViewById(R.id.fab_add).setOnClickListener(v -> {
            Intent intent = new Intent(this, AddScriptActivity.class);
            putMotionOrigin(intent, v);
            addLogLauncher.launch(intent);
            overridePendingTransition(0, 0);
        });
        findViewById(R.id.button_clean_all).setOnClickListener(v -> confirmCleanAll());
        scripts.addAll(repository.loadAll());
        refreshUi();
    }

    static void setUnderlyingSheetProgress(float progress) {
        MainActivity activity = activeInstance.get();
        if (activity == null) return;
        float p = Math.max(0f, Math.min(1f, progress));
        View screen = activity.findViewById(android.R.id.content);
        if (screen != null && screen.getWidth() > 0) {
            screen.setPivotX(screen.getWidth() * 0.5f);
            screen.setPivotY(0f);
            float bgScale = 1f - p * 0.032f;
            screen.setScaleX(bgScale);
            screen.setScaleY(bgScale);
            screen.setAlpha(1f - p * 0.34f);
        }
        View fab = activity.findViewById(R.id.fab_add);
        if (fab != null) {
            float fabScale = 1f - p * 0.14f;
            fab.setScaleX(fabScale);
            fab.setScaleY(fabScale);
            fab.setRotation(p * 45f);
            fab.setAlpha(Math.max(0f, 1f - p * 1.4f));
        }
    }

    @Override protected void onDestroy() {
        if (activeInstance.get() == this) {
            setUnderlyingSheetProgress(0f);
            activeInstance.clear();
        }
        super.onDestroy();
    }

    @Override public void onRemove(Script script, int position) {
        scripts.remove(position);
        repository.saveAll(scripts);
        adapter.notifyItemRemoved(position);
        refreshUi();
    }


    @Override public void onEdit(Script script) {
        Intent intent = new Intent(this, AddScriptActivity.class);
        intent.putExtra(AddScriptActivity.EXTRA_EDIT_ID, script.id);
        intent.putExtra(AddScriptActivity.EXTRA_INITIAL_NAME, script.name);
        intent.putExtra(AddScriptActivity.EXTRA_INITIAL_URI, script.logUri);
        intent.putExtra(AddScriptActivity.EXTRA_INITIAL_FORMAT, script.format);
        int position = scripts.indexOf(script);
        RecyclerView.ViewHolder holder = position >= 0
            ? recyclerScripts.findViewHolderForAdapterPosition(position) : null;
        View anchor = holder != null ? holder.itemView : findViewById(R.id.fab_add);
        putMotionOrigin(intent, anchor);
        addLogLauncher.launch(intent);
        overridePendingTransition(0, 0);
    }

    private void putMotionOrigin(Intent intent, View anchor) {
        if (anchor == null) return;
        int[] location = new int[2];
        anchor.getLocationOnScreen(location);
        intent.putExtra(AddScriptActivity.EXTRA_MOTION_ORIGIN_X,
            location[0] + anchor.getWidth() / 2);
        intent.putExtra(AddScriptActivity.EXTRA_MOTION_ORIGIN_Y,
            location[1] + anchor.getHeight() / 2);
    }

    @Override public void onClean(Script script) {
        AlertDialog dialog = new MaterialAlertDialogBuilder(this)
            .setCustomTitle(makeConfirmationTitle(getString(R.string.clean_log_title), 0xFFE7C66A))
            .setMessage(getString(R.string.clean_log_message, script.name))
            .setNegativeButton(R.string.cancel, null)
            .setPositiveButton(R.string.clean, (d, which) -> {
                boolean ok = LogTailer.clear(this, script.logUri);
                Toast.makeText(this, ok ? R.string.clean_success : R.string.clean_failed, Toast.LENGTH_SHORT).show();
                adapter.notifyDataSetChanged();
            }).create();
        styleConfirmationDialog(dialog);
        dialog.show();
    }

    private void confirmCleanAll() {
        if (scripts.isEmpty()) {
            Toast.makeText(this, R.string.no_logs_to_clean, Toast.LENGTH_SHORT).show();
            return;
        }
        AlertDialog dialog = new MaterialAlertDialogBuilder(this)
            .setCustomTitle(makeConfirmationTitle(getString(R.string.clean_all_title), 0xFFE56A60))
            .setMessage(R.string.clean_all_message)
            .setNegativeButton(R.string.cancel, null)
            .setPositiveButton(R.string.clean_all, (d, which) -> {
                int cleared = 0;
                for (Script script : scripts) if (LogTailer.clear(this, script.logUri)) cleared++;
                adapter.notifyDataSetChanged();
                Toast.makeText(this, getString(R.string.clean_all_result, cleared, scripts.size()), Toast.LENGTH_LONG).show();
            }).create();
        styleConfirmationDialog(dialog);
        dialog.show();
    }



    private View makeConfirmationTitle(String title, int iconColor) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        int horizontal = dp(24);
        int vertical = dp(20);
        row.setPadding(horizontal, vertical, horizontal, dp(8));

        ImageView icon = new ImageView(this);
        icon.setImageResource(R.drawable.ic_alert_triangle);
        icon.setColorFilter(iconColor);
        LinearLayout.LayoutParams iconParams = new LinearLayout.LayoutParams(dp(22), dp(22));
        iconParams.setMarginEnd(dp(12));
        row.addView(icon, iconParams);

        TextView label = new TextView(this);
        label.setText(title);
        label.setTextColor(ContextCompat.getColor(this, R.color.text_primary));
        label.setTextSize(TypedValue.COMPLEX_UNIT_SP, 19);
        label.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        row.addView(label, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1));
        return row;
    }

    private int dp(int value) {
        return (int) (value * getResources().getDisplayMetrics().density + 0.5f);
    }

    private void styleConfirmationDialog(AlertDialog dialog) {
        dialog.setOnShowListener(ignored -> {
            if (dialog.getWindow() != null) {
                dialog.getWindow().setBackgroundDrawable(
                    ContextCompat.getDrawable(this, R.drawable.bg_dialog));
            }
            TextView title = dialog.findViewById(androidx.appcompat.R.id.alertTitle);
            TextView message = dialog.findViewById(android.R.id.message);
            int primary = ContextCompat.getColor(this, R.color.text_primary);
            int secondary = ContextCompat.getColor(this, R.color.text_secondary);
            int accent = ContextCompat.getColor(this, R.color.accent_orange);
            if (title != null) {
                title.setTextColor(primary);
                title.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
            }
            if (message != null) message.setTextColor(secondary);
            Button negative = dialog.getButton(AlertDialog.BUTTON_NEGATIVE);
            Button positive = dialog.getButton(AlertDialog.BUTTON_POSITIVE);
            for (Button button : new Button[]{negative, positive}) {
                if (button != null) {
                    button.setTextColor(accent);
                    button.setAllCaps(false);
                    button.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
                }
            }
        });
    }

    private void refreshUi() {
        textSubtitle.setText(getString(R.string.subtitle_logs, scripts.size()));
        layoutEmpty.setVisibility(scripts.isEmpty() ? View.VISIBLE : View.GONE);
        renderTimeoutSection();
    }

    private void renderTimeoutSection() {
        timeoutSection.setVisibility(scripts.isEmpty() ? View.GONE : View.VISIBLE);
        availableScriptsContainer.removeAllViews();
        configuredTimeoutsContainer.removeAllViews();
        int configured = 0;
        for (Script script : scripts) {
            availableScriptsContainer.addView(createTimeoutChip(script, false, 0));
            if (script.inactivityTimeoutMinutes > 0) {
                configuredTimeoutsContainer.addView(createTimeoutChip(script, true, configured));
                configured++;
            }
        }
        configuredTimeoutsSection.setVisibility(configured > 0 ? View.VISIBLE : View.GONE);
    }

    private View createTimeoutChip(Script script, boolean configured, int gradientIndex) {
        LinearLayout chip = new LinearLayout(this);
        chip.setOrientation(LinearLayout.VERTICAL);
        chip.setGravity(Gravity.CENTER_VERTICAL);
        chip.setPadding(dp(12), dp(9), dp(12), dp(9));
        chip.setBackground(configured
            ? new TimeoutGradientDrawable(gradientIndex)
            : ContextCompat.getDrawable(this, R.drawable.bg_mini_card));
        chip.setClickable(true);
        chip.setFocusable(true);
        LinearLayout.LayoutParams chipParams = new LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        chipParams.setMarginEnd(dp(8));
        chip.setLayoutParams(chipParams);

        LinearLayout nameRow = new LinearLayout(this);
        nameRow.setOrientation(LinearLayout.HORIZONTAL);
        nameRow.setGravity(Gravity.CENTER_VERTICAL);
        TextView name = new TextView(this);
        name.setText(script.name);
        name.setTextColor(ContextCompat.getColor(this, R.color.text_primary));
        name.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        name.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        name.setMaxWidth(dp(150));
        name.setMaxLines(1);
        name.setEllipsize(android.text.TextUtils.TruncateAt.END);
        nameRow.addView(name);
        ImageView code = new ImageView(this);
        code.setImageResource(R.drawable.ic_code_small);
        LinearLayout.LayoutParams codeParams = new LinearLayout.LayoutParams(dp(12), dp(12));
        codeParams.setMarginStart(dp(7));
        nameRow.addView(code, codeParams);
        chip.addView(nameRow);

        if (configured) {
            LinearLayout timeRow = new LinearLayout(this);
            timeRow.setOrientation(LinearLayout.HORIZONTAL);
            timeRow.setGravity(Gravity.CENTER_VERTICAL);
            timeRow.setPadding(0, dp(5), 0, 0);
            TextView time = new TextView(this);
            time.setText(getString(R.string.timeout_minutes_value, script.inactivityTimeoutMinutes));
            time.setTextColor(ContextCompat.getColor(this, R.color.text_secondary));
            time.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11);
            timeRow.addView(time);
            ImageView clock = new ImageView(this);
            clock.setImageResource(R.drawable.ic_clock_small);
            LinearLayout.LayoutParams clockParams = new LinearLayout.LayoutParams(dp(12), dp(12));
            clockParams.setMarginStart(dp(6));
            timeRow.addView(clock, clockParams);
            chip.addView(timeRow);
        }
        chip.setOnClickListener(v -> showTimeoutDialog(script));
        return chip;
    }

    private void showTimeoutDialog(Script script) {
        LinearLayout content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setPadding(dp(22), dp(16), dp(22), dp(4));

        LinearLayout titleRow = new LinearLayout(this);
        titleRow.setOrientation(LinearLayout.HORIZONTAL);
        titleRow.setGravity(Gravity.CENTER_VERTICAL);
        ImageView clock = new ImageView(this);
        clock.setImageResource(R.drawable.ic_clock_small);
        clock.setColorFilter(0xFFFF7656);
        titleRow.addView(clock, new LinearLayout.LayoutParams(dp(20), dp(20)));
        TextView title = new TextView(this);
        title.setText(R.string.timeout_dialog_title);
        title.setTextColor(ContextCompat.getColor(this, R.color.text_primary));
        title.setTextSize(TypedValue.COMPLEX_UNIT_SP, 17);
        title.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        LinearLayout.LayoutParams titleParams = new LinearLayout.LayoutParams(0,
            LinearLayout.LayoutParams.WRAP_CONTENT, 1);
        titleParams.setMarginStart(dp(10));
        titleRow.addView(title, titleParams);
        content.addView(titleRow);

        TextView message = new TextView(this);
        message.setText(R.string.timeout_dialog_message);
        message.setTextColor(ContextCompat.getColor(this, R.color.text_secondary));
        message.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        message.setPadding(0, dp(12), 0, dp(14));
        content.addView(message);

        EditText minutes = new EditText(this);
        minutes.setSingleLine(true);
        minutes.setInputType(InputType.TYPE_CLASS_NUMBER);
        minutes.setHint(R.string.timeout_minutes_hint);
        minutes.setTextColor(ContextCompat.getColor(this, R.color.text_primary));
        minutes.setHintTextColor(ContextCompat.getColor(this, R.color.text_secondary));
        minutes.setBackground(ContextCompat.getDrawable(this, R.drawable.bg_input));
        minutes.setPadding(dp(14), 0, dp(14), 0);
        minutes.setText(script.inactivityTimeoutMinutes > 0
            ? String.valueOf(script.inactivityTimeoutMinutes) : "6");
        content.addView(minutes, new LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, dp(48)));

        LinearLayout presets = new LinearLayout(this);
        presets.setOrientation(LinearLayout.HORIZONTAL);
        presets.setGravity(Gravity.CENTER_VERTICAL);
        presets.setPadding(0, dp(12), 0, 0);
        int[] values = {1, 3, 6, 10, 15};
        for (int value : values) {
            TextView preset = new TextView(this);
            preset.setText(value + "m");
            preset.setTextColor(ContextCompat.getColor(this, R.color.text_primary));
            preset.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11);
            preset.setGravity(Gravity.CENTER);
            preset.setPadding(dp(9), dp(7), dp(9), dp(7));
            preset.setBackground(ContextCompat.getDrawable(this, R.drawable.bg_mini_card));
            LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            params.setMarginEnd(dp(7));
            presets.addView(preset, params);
            preset.setOnClickListener(v -> minutes.setText(String.valueOf(value)));
        }
        content.addView(presets);

        AlertDialog dialog = new MaterialAlertDialogBuilder(this)
            .setView(content)
            .setNegativeButton(R.string.cancel, null)
            .setPositiveButton(R.string.save_timeout, null)
            .create();
        dialog.setOnShowListener(ignored -> {
            if (dialog.getWindow() != null) {
                dialog.getWindow().setBackgroundDrawable(
                    ContextCompat.getDrawable(this, R.drawable.bg_dialog));
            }
            for (Button button : new Button[]{
                    dialog.getButton(AlertDialog.BUTTON_NEGATIVE),
                    dialog.getButton(AlertDialog.BUTTON_POSITIVE)}) {
                if (button != null) {
                    button.setTextColor(ContextCompat.getColor(this, R.color.accent_orange));
                    button.setAllCaps(false);
                    button.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
                }
            }
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
                String raw = minutes.getText().toString().trim();
                int value;
                try { value = Integer.parseInt(raw); }
                catch (Exception e) { value = 0; }
                if (value <= 0 || value > 10080) {
                    minutes.setError(getString(R.string.timeout_invalid));
                    return;
                }
                script.inactivityTimeoutMinutes = value;
                repository.saveAll(scripts);
                adapter.notifyDataSetChanged();
                renderTimeoutSection();
                Toast.makeText(this, R.string.timeout_saved, Toast.LENGTH_SHORT).show();
                dialog.dismiss();
            });
        });
        dialog.show();
    }
}