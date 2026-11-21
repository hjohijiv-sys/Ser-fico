package com.serafico.orchestrator;

import android.content.Intent;
import android.app.AlertDialog;
import android.widget.Toast;
import android.os.Bundle;
import android.view.View;
import android.widget.TextView;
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
        new AlertDialog.Builder(this)
            .setTitle(R.string.clean_log_title)
            .setMessage(getString(R.string.clean_log_message, script.name))
            .setNegativeButton(R.string.cancel, null)
            .setPositiveButton(R.string.clean, (dialog, which) -> {
                boolean ok = LogTailer.clear(this, script.logUri);
                Toast.makeText(this, ok ? R.string.clean_success : R.string.clean_failed, Toast.LENGTH_SHORT).show();
                adapter.notifyDataSetChanged();
            }).show();
    }

    private void confirmCleanAll() {
        if (scripts.isEmpty()) {
            Toast.makeText(this, R.string.no_logs_to_clean, Toast.LENGTH_SHORT).show();
            return;
        }
        new AlertDialog.Builder(this)
            .setTitle(R.string.clean_all_title)
            .setMessage(R.string.clean_all_message)
            .setNegativeButton(R.string.cancel, null)
            .setPositiveButton(R.string.clean_all, (dialog, which) -> {
                int cleared = 0;
                for (Script script : scripts) if (LogTailer.clear(this, script.logUri)) cleared++;
                adapter.notifyDataSetChanged();
                Toast.makeText(this, getString(R.string.clean_all_result, cleared, scripts.size()), Toast.LENGTH_LONG).show();
            }).show();
    }

    private void refreshUi() {
        textSubtitle.setText(getString(R.string.subtitle_logs, scripts.size()));
        layoutEmpty.setVisibility(scripts.isEmpty() ? View.VISIBLE : View.GONE);
    }
}