package com.serafico.orchestrator;

import android.content.Intent;
import androidx.appcompat.app.AlertDialog;
import android.widget.Toast;
import android.os.Bundle;
import android.view.View;
import android.widget.TextView;
import android.widget.Button;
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

public class MainActivity extends AppCompatActivity implements ScriptAdapter.Listener {
    private ScriptRepository repository;
    private final List<Script> scripts = new ArrayList<>();
    private ScriptAdapter adapter;
    private TextView textSubtitle;
    private View layoutEmpty;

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
                        scripts.set(i, new Script(editId, name, uri, format));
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
        repository = new ScriptRepository(this);
        textSubtitle = findViewById(R.id.text_subtitle);
        layoutEmpty = findViewById(R.id.layout_empty);
        RecyclerView recycler = findViewById(R.id.recycler_scripts);
        recycler.setLayoutManager(new LinearLayoutManager(this));
        adapter = new ScriptAdapter(scripts, this);
        recycler.setAdapter(adapter);
        findViewById(R.id.fab_add).setOnClickListener(v -> addLogLauncher.launch(new Intent(this, AddScriptActivity.class)));
        findViewById(R.id.button_clean_all).setOnClickListener(v -> confirmCleanAll());
        scripts.addAll(repository.loadAll());
        refreshUi();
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
        addLogLauncher.launch(intent);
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
    }
}