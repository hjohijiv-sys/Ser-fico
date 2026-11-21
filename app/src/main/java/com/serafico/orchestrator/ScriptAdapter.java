package com.serafico.orchestrator;

import android.os.Handler;
import android.os.Looper;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;
import androidx.annotation.NonNull;
import androidx.recyclerview.widget.RecyclerView;
import java.util.List;

public class ScriptAdapter extends RecyclerView.Adapter<ScriptAdapter.ViewHolder> {
    public interface Listener { void onRemove(Script script, int position); }
    private final List<Script> scripts;
    private final Listener listener;
    private final Handler handler = new Handler(Looper.getMainLooper());

    public ScriptAdapter(List<Script> scripts, Listener listener) { this.scripts = scripts; this.listener = listener; }
    @NonNull @Override public ViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int type) {
        return new ViewHolder(LayoutInflater.from(parent.getContext()).inflate(R.layout.item_script, parent, false));
    }
    @Override public void onBindViewHolder(@NonNull ViewHolder holder, int position) { holder.bind(scripts.get(position)); }
    @Override public int getItemCount() { return scripts.size(); }

    public class ViewHolder extends RecyclerView.ViewHolder {
        final TextView textName, textStatus, textLog, buttonRemove;
        final Runnable refresh = new Runnable() {
            @Override public void run() {
                int pos = getBindingAdapterPosition();
                if (pos == RecyclerView.NO_POSITION) return;
                refreshLog(scripts.get(pos));
                handler.postDelayed(this, 2000);
            }
        };
        ViewHolder(@NonNull View item) {
            super(item);
            textName = item.findViewById(R.id.text_name);
            textStatus = item.findViewById(R.id.text_status);
            textLog = item.findViewById(R.id.text_log);
            buttonRemove = item.findViewById(R.id.button_remove);
        }
        void bind(Script log) {
            textName.setText(log.name);
            textStatus.setText(LogTailer.displayName(itemView.getContext(), android.net.Uri.parse(log.logUri)));
            buttonRemove.setOnClickListener(v -> {
                int pos = getBindingAdapterPosition();
                if (pos != RecyclerView.NO_POSITION) listener.onRemove(scripts.get(pos), pos);
            });
            handler.removeCallbacks(refresh);
            refreshLog(log);
            handler.postDelayed(refresh, 2000);
        }
        private void refreshLog(Script log) {
            String content = LogTailer.tail(itemView.getContext(), log.logUri, 60, 6000);
            textLog.setText(content == null ? itemView.getContext().getString(R.string.log_empty) : content);
        }
    }
}