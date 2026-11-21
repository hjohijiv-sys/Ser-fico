package com.serafico.orchestrator;

import android.os.Handler;
import android.os.Looper;
import android.view.LayoutInflater;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ScrollView;
import android.widget.TextView;
import androidx.annotation.NonNull;
import androidx.core.content.ContextCompat;
import androidx.recyclerview.widget.RecyclerView;
import java.util.List;
import java.util.Objects;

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

    @Override public void onViewRecycled(@NonNull ViewHolder holder) {
        handler.removeCallbacks(holder.refresh);
        holder.resetRenderedContent();
        super.onViewRecycled(holder);
    }

    public class ViewHolder extends RecyclerView.ViewHolder {
        final TextView textName, textStatus, textFormat, textLog, buttonRemove;
        final ScrollView scrollLog;
        private String lastRawContent;
        private boolean hasRenderedContent;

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
            textFormat = item.findViewById(R.id.text_format);
            textLog = item.findViewById(R.id.text_log);
            buttonRemove = item.findViewById(R.id.button_remove);
            scrollLog = item.findViewById(R.id.scroll_log);
            scrollLog.setOnTouchListener((view, event) -> {
                ViewParentRequest.disallow(view, event);
                return false;
            });
        }

        void bind(Script log) {
            handler.removeCallbacks(refresh);
            resetRenderedContent();
            textName.setText(log.name);
            textStatus.setText(LogTailer.displayName(itemView.getContext(), android.net.Uri.parse(log.logUri)));
            textFormat.setText(itemView.getContext().getString(R.string.label_format_value, LogFormat.label(log.format)));
            buttonRemove.setOnClickListener(v -> {
                int pos = getBindingAdapterPosition();
                if (pos != RecyclerView.NO_POSITION) listener.onRemove(scripts.get(pos), pos);
            });
            refreshLog(log);
            handler.postDelayed(refresh, 2000);
        }

        private void resetRenderedContent() {
            lastRawContent = null;
            hasRenderedContent = false;
        }

        private void refreshLog(Script log) {
            String content = LogTailer.tail(itemView.getContext(), log.logUri, 60, 6000);

            // Compare the source bytes/text, not the formatted TextView. Rendered Markdown
            // and pretty-printed JSON naturally differ from their raw source representation.
            if (hasRenderedContent && Objects.equals(content, lastRawContent)) return;
            lastRawContent = content;
            hasRenderedContent = true;

            String next = content == null
                ? itemView.getContext().getString(R.string.log_empty)
                : content;

            boolean wasAtBottom = scrollLog.getChildAt(0) == null ||
                scrollLog.getChildAt(0).getBottom() <= scrollLog.getScrollY() + scrollLog.getHeight() + 8;
            int defaultColor = ContextCompat.getColor(itemView.getContext(), R.color.text_log);
            textLog.setText(LogFormatRenderer.render(next, log.format, defaultColor));
            textLog.post(() -> {
                int minHeight = dp(110);
                int maxHeight = dp(230);
                int contentHeight = textLog.getLineCount() * textLog.getLineHeight()
                    + textLog.getPaddingTop() + textLog.getPaddingBottom() + dp(20);
                ViewGroup.LayoutParams params = scrollLog.getLayoutParams();
                params.height = Math.min(maxHeight, Math.max(minHeight, contentHeight));
                scrollLog.setLayoutParams(params);
                if (wasAtBottom) scrollLog.post(() -> scrollLog.fullScroll(View.FOCUS_DOWN));
            });
        }

        private int dp(int value) {
            return (int) (value * itemView.getResources().getDisplayMetrics().density + 0.5f);
        }
    }

    private static class ViewParentRequest {
        static void disallow(View view, MotionEvent event) {
            if (event.getActionMasked() == MotionEvent.ACTION_DOWN ||
                event.getActionMasked() == MotionEvent.ACTION_MOVE) {
                if (view.getParent() != null) view.getParent().requestDisallowInterceptTouchEvent(true);
            } else if (event.getActionMasked() == MotionEvent.ACTION_UP ||
                event.getActionMasked() == MotionEvent.ACTION_CANCEL) {
                if (view.getParent() != null) view.getParent().requestDisallowInterceptTouchEvent(false);
            }
        }
    }
}
