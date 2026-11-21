package com.serafico.orchestrator;

import android.app.Activity;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.widget.EditText;
import android.widget.TextView;
import android.widget.Toast;
import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.appcompat.app.AppCompatActivity;

/** Cadastro de um nome e de um arquivo .log existente. */
public class AddScriptActivity extends AppCompatActivity {
    public static final String EXTRA_RESULT_NAME = "result_name";
    public static final String EXTRA_RESULT_LOG_URI = "result_log_uri";
    private EditText inputName;
    private TextView selectedFile;
    private Uri selectedUri;

    private final ActivityResultLauncher<Intent> filePicker =
        registerForActivityResult(new ActivityResultContracts.StartActivityForResult(), result -> {
            if (result.getResultCode() != Activity.RESULT_OK || result.getData() == null) return;
            Uri uri = result.getData().getData();
            if (uri == null) return;
            String name = LogTailer.displayName(this, uri);
            if (name == null || !name.toLowerCase().endsWith(".log")) {
                Toast.makeText(this, "Selecione um arquivo .log", Toast.LENGTH_SHORT).show();
                return;
            }
            int flags = result.getData().getFlags() & (Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION);
            try { getContentResolver().takePersistableUriPermission(uri, flags & Intent.FLAG_GRANT_READ_URI_PERMISSION); }
            catch (Exception ignored) {}
            selectedUri = uri;
            selectedFile.setText(name);
        });

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        setContentView(R.layout.activity_add_script);
        inputName = findViewById(R.id.input_name);
        selectedFile = findViewById(R.id.selected_file);
        findViewById(R.id.button_close).setOnClickListener(v -> finish());
        findViewById(R.id.button_pick).setOnClickListener(v -> {
            Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT);
            intent.addCategory(Intent.CATEGORY_OPENABLE);
            intent.setType("*/*");
            intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION);
            filePicker.launch(intent);
        });
        findViewById(R.id.button_save).setOnClickListener(v -> save());
    }

    private void save() {
        String name = inputName.getText().toString().trim();
        if (name.isEmpty()) { Toast.makeText(this, "Dê um nome para identificar o log", Toast.LENGTH_SHORT).show(); return; }
        if (selectedUri == null) { Toast.makeText(this, "Anexe um arquivo .log", Toast.LENGTH_SHORT).show(); return; }
        Intent data = new Intent();
        data.putExtra(EXTRA_RESULT_NAME, name);
        data.putExtra(EXTRA_RESULT_LOG_URI, selectedUri.toString());
        setResult(RESULT_OK, data);
        finish();
    }
}