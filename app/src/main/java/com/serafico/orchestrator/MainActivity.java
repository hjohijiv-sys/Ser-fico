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

    private void refreshUi() {
        textSubtitle.setText(getString(R.string.subtitle_logs, scripts.size()));
        layoutEmpty.setVisibility(scripts.isEmpty() ? View.VISIBLE : View.GONE);
    }
}