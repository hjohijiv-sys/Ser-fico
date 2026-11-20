package com.serafico.orchestrator;

import android.content.Intent;
import android.os.Bundle;
import android.view.View;
import android.widget.TextView;
import android.widget.Toast;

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

    private final ActivityResultLauncher<Intent> addScriptLauncher =
            registerForActivityResult(new ActivityResultContracts.StartActivityForResult(), result -> {
                if (result.getResultCode() != RESULT_OK || result.getData() == null) return;
                Intent data = result.getData();
                onScriptCreated(
                        data.getStringExtra(AddScriptActivity.EXTRA_RESULT_NAME),
                        data.getStringExtra(AddScriptActivity.EXTRA_RESULT_SCRIPT_CONTENT),
                        data.getStringExtra(AddScriptActivity.EXTRA_RESULT_LOG_PATH)
                );
            });

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);

        repository = new ScriptRepository(this);
        textSubtitle = findViewById(R.id.text_subtitle);
        layoutEmpty = findViewById(R.id.layout_empty);

        RecyclerView recycler = findViewById(R.id.recycler_scripts);
        recycler.setLayoutManager(new LinearLayoutManager(this));
        adapter = new ScriptAdapter(scripts, this);
        recycler.setAdapter(adapter);

        findViewById(R.id.fab_add).setOnClickListener(v ->
                addScriptLauncher.launch(new Intent(this, AddScriptActivity.class)));

        scripts.addAll(repository.loadAll());
        refreshUi();
    }

    private void onScriptCreated(String name, String scriptContent, String logPath) {
        if (name == null || scriptContent == null || logPath == null) return;

        String scriptPath = TermuxCommandHelper.SCRIPTS_DIR + "/" +
                name.toLowerCase().replaceAll("[^a-z0-9-]+", "-") + ".sh";

        Script script = new Script(ScriptRepository.newId(), name, scriptPath, logPath);
        scripts.add(0, script);
        repository.saveAll(scripts);
        adapter.notifyItemInserted(0);
        refreshUi();

        try {
            TermuxCommandHelper.writeScript(this, scriptPath, scriptContent);
            Toast.makeText(this, "Script \"" + name + "\" criado no Termux", Toast.LENGTH_SHORT).show();
        } catch (Exception e) {
            Toast.makeText(this, "Script salvo, mas não enviado ao Termux: " + e.getMessage(),
                    Toast.LENGTH_LONG).show();
        }
    }

    @Override
    public void onToggle(Script script, int position) {
        if (script.running) {
            script.running = false;
            try {
                TermuxCommandHelper.stopScript(this, script.scriptPath);
            } catch (Exception e) {
                Toast.makeText(this, "Falha ao parar: " + e.getMessage(), Toast.LENGTH_SHORT).show();
            }
        } else {
            script.running = true;
            try {
                TermuxCommandHelper.runScript(this, script.scriptPath, script.logPath);
            } catch (Exception e) {
                script.running = false;
                Toast.makeText(this, "Falha ao executar: " + e.getMessage(), Toast.LENGTH_SHORT).show();
            }
        }
        repository.saveAll(scripts);
        adapter.notifyItemChanged(position);
        refreshUi();
    }

    private void refreshUi() {
        int running = 0;
        for (Script s : scripts) if (s.running) running++;

        textSubtitle.setText(getString(R.string.subtitle_active, running, scripts.size()));
        layoutEmpty.setVisibility(scripts.isEmpty() ? View.VISIBLE : View.GONE);
    }
}
