package com.serafico.orchestrator;

import android.app.Activity;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.widget.ArrayAdapter;
import android.widget.EditText;
import android.widget.Spinner;
import android.widget.TextView;
import android.widget.Toast;
import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.appcompat.app.AppCompatActivity;

/** Adds a display name, format and existing .log file. */
public class AddScriptActivity extends AppCompatActivity {
    public static final String EXTRA_RESULT_NAME = "result_name";
    public static final String EXTRA_RESULT_LOG_URI = "result_log_uri";
    public static final String EXTRA_RESULT_FORMAT = "result_format";
    private EditText inputName;
    private TextView selectedFile;
    private Spinner spinnerFormat;
    private Uri selectedUri;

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
        spinnerFormat = findViewById(R.id.spinner_format);
        ArrayAdapter<CharSequence> formats = ArrayAdapter.createFromResource(this,
            R.array.log_formats, android.R.layout.simple_spinner_item);
        formats.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
        spinnerFormat.setAdapter(formats);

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
        if (name.isEmpty()) { Toast.makeText(this, R.string.error_name_required, Toast.LENGTH_SHORT).show(); return; }
        if (selectedUri == null) { Toast.makeText(this, R.string.error_file_required, Toast.LENGTH_SHORT).show(); return; }
        String[] values = {LogFormat.PLAIN, LogFormat.ANSI, LogFormat.HTML, LogFormat.MARKDOWN, LogFormat.JSON};
        Intent data = new Intent();
        data.putExtra(EXTRA_RESULT_NAME, name);
        data.putExtra(EXTRA_RESULT_LOG_URI, selectedUri.toString());
        data.putExtra(EXTRA_RESULT_FORMAT, values[spinnerFormat.getSelectedItemPosition()]);
        setResult(RESULT_OK, data);
        finish();
    }
}