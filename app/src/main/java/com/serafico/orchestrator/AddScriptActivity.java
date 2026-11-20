package com.serafico.orchestrator;

import android.content.Intent;
import android.os.Bundle;
import android.text.TextUtils;
import android.view.View;
import android.widget.EditText;
import android.widget.TextView;
import android.widget.Toast;

import androidx.appcompat.app.AppCompatActivity;

/** Formulário para cadastrar um novo script: nome, conteúdo e para onde ele deve logar. */
public class AddScriptActivity extends AppCompatActivity {

    public static final String EXTRA_RESULT_NAME = "result_name";
    public static final String EXTRA_RESULT_SCRIPT_CONTENT = "result_script_content";
    public static final String EXTRA_RESULT_LOG_PATH = "result_log_path";

    private EditText inputName;
    private EditText inputScript;
    private EditText inputLogPath;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_add_script);

        inputName = findViewById(R.id.input_name);
        inputScript = findViewById(R.id.input_script);
        inputLogPath = findViewById(R.id.input_log_path);

        findViewById(R.id.button_close).setOnClickListener(v -> finish());
        findViewById(R.id.button_save).setOnClickListener(v -> save());

        inputName.setOnFocusChangeListener((v, hasFocus) -> {
            if (!hasFocus) autofillLogPath();
        });
    }

    /** Sugere automaticamente um caminho de log em /sdcard baseado no nome do script. */
    private void autofillLogPath() {
        String name = inputName.getText().toString().trim();
        if (name.isEmpty() || !TextUtils.isEmpty(inputLogPath.getText())) return;
        String slug = name.toLowerCase().replaceAll("[^a-z0-9-]+", "-");
        inputLogPath.setText("/sdcard/Serafico/logs/" + slug + ".log");
    }

    private void save() {
        String name = inputName.getText().toString().trim();
        String script = inputScript.getText().toString();
        String logPath = inputLogPath.getText().toString().trim();

        if (name.isEmpty()) {
            Toast.makeText(this, "Dê um nome ao script", Toast.LENGTH_SHORT).show();
            return;
        }
        if (script.trim().isEmpty()) {
            Toast.makeText(this, "O script está vazio", Toast.LENGTH_SHORT).show();
            return;
        }
        if (logPath.isEmpty()) {
            Toast.makeText(this, "Informe onde o log deve ser salvo", Toast.LENGTH_SHORT).show();
            return;
        }

        Intent data = new Intent();
        data.putExtra(EXTRA_RESULT_NAME, name);
        data.putExtra(EXTRA_RESULT_SCRIPT_CONTENT, script);
        data.putExtra(EXTRA_RESULT_LOG_PATH, logPath);
        setResult(RESULT_OK, data);
        finish();
    }
}
