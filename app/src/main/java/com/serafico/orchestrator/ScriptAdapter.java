package com.serafico.orchestrator;

import android.os.Handler;
import android.os.Looper;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.RecyclerView;

import java.util.List;

/**
 * Adapta a lista de scripts para cards. Cada card, enquanto "em execução",
 * reles o próprio .log a cada 1.5s e mostra as últimas linhas logo abaixo
 * do nome do script.
 */
public class ScriptAdapter extends RecyclerView.Adapter<ScriptAdapter.ViewHolder> {

    public interface Listener {
        void onToggle(Script script, int position);
    }

    private final List<Script> scripts;
    private final Listener listener;
    private final Handler handler = new Handler(Looper.getMainLooper());

    public ScriptAdapter(List<Script> scripts, Listener listener) {
        this.scripts = scripts;
        this.listener = listener;
    }

    @NonNull
    @Override
    public ViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        View view = LayoutInflater.from(parent.getContext())
                .inflate(R.layout.item_script, parent, false);
        return new ViewHolder(view);
    }

    @Override
    public void onBindViewHolder(@NonNull ViewHolder holder, int position) {
        Script script = scripts.get(position);
        holder.bind(script);
    }

    @Override
    public int getItemCount() {
        return scripts.size();
    }

    public class ViewHolder extends RecyclerView.ViewHolder {
        final TextView textName;
        final TextView textStatus;
        final TextView textLog;
        final TextView textToggle;
        final ImageView iconToggle;
        final LinearLayout buttonToggle;

        private final Runnable refreshLog = new Runnable() {
            @Override
            public void run() {
                int pos = getBindingAdapterPosition();
                if (pos == RecyclerView.NO_POSITION) return;
                Script script = scripts.get(pos);
                refreshLogOnce(script);
                if (script.running) handler.postDelayed(this, 1500);
            }
        };

        ViewHolder(@NonNull View itemView) {
            super(itemView);
            textName = itemView.findViewById(R.id.text_name);
            textStatus = itemView.findViewById(R.id.text_status);
            textLog = itemView.findViewById(R.id.text_log);
            textToggle = itemView.findViewById(R.id.text_toggle);
            iconToggle = itemView.findViewById(R.id.icon_toggle);
            buttonToggle = itemView.findViewById(R.id.button_toggle);
        }

        void bind(Script script) {
            textName.setText(script.name);
            applyRunningState(script);

            buttonToggle.setOnClickListener(v -> {
                int pos = getBindingAdapterPosition();
                if (pos == RecyclerView.NO_POSITION) return;
                listener.onToggle(scripts.get(pos), pos);
            });

            handler.removeCallbacks(refreshLog);
            refreshLogOnce(script);
            if (script.running) handler.postDelayed(refreshLog, 1500);
        }

        private void applyRunningState(Script script) {
            if (script.running) {
                textStatus.setText("Em execução…");
                textToggle.setText(R.string.stop);
                iconToggle.setImageResource(R.drawable.ic_stop);
                buttonToggle.setBackgroundResource(R.drawable.bg_pill_running);
            } else {
                textStatus.setText("Parado");
                textToggle.setText(R.string.run);
                iconToggle.setImageResource(R.drawable.ic_play);
                buttonToggle.setBackgroundResource(R.drawable.bg_pill_run);
            }
        }

        private void refreshLogOnce(Script script) {
            applyRunningState(script);
            String tail = LogTailer.tail(script.logPath, 60, 4000);
            textLog.setText(tail == null ? textLog.getContext().getString(R.string.log_empty) : tail);
        }
    }
}
