package com.serafico.orchestrator;

import android.os.Handler;
import android.os.Looper;
import android.view.LayoutInflater;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.EditText;
import android.text.TextWatcher;
import android.text.Editable;
import android.text.SpannableString;
import android.text.Spanned;
import android.text.style.BackgroundColorSpan;
import android.text.style.ForegroundColorSpan;
import android.text.style.StyleSpan;

import android.graphics.Typeface;
import java.util.Locale;
import androidx.annotation.NonNull;
import androidx.core.content.ContextCompat;
import androidx.recyclerview.widget.RecyclerView;
import java.util.List;
import java.util.Objects;
import java.util.HashSet;
import java.util.Set;

public class ScriptAdapter extends RecyclerView.Adapter<ScriptAdapter.ViewHolder> {
    public interface Listener { void onRemove(Script script, int position); void onEdit(Script script); void onClean(Script script); }
    private final List<Script> scripts;
    private final Listener listener;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Set<String> expandedLogPanels = new HashSet<>();

    public ScriptAdapter(List<Script> scripts, Listener listener) { this.scripts = scripts; this.listener = listener; }
    @NonNull @Override public ViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int type) {
        return new ViewHolder(LayoutInflater.from(parent.getContext()).inflate(R.layout.item_script, parent, false));
    }
    @Override public void onBindViewHolder(@NonNull ViewHolder holder, int position) { holder.bind(scripts.get(position)); }
    @Override public int getItemCount() { return scripts.size(); }

    @Override public void onViewRecycled(@NonNull ViewHolder holder) {
        handler.removeCallbacks(holder.refresh);
        holder.resetRenderedContent();
        holder.stopStateAnimation();
        super.onViewRecycled(holder);
    }

    public class ViewHolder extends RecyclerView.ViewHolder {
        final TextView textName, textStatus, textFormat, textLog, textState;
        final EqualizerBarsView stateAnimation;
        final View buttonRemove, buttonEdit, buttonClean, logPanelToggle, logPanelContent;
        final EditText inputSearch;
        final ScrollView scrollLog;
        final android.widget.ImageView logPanelExpandIcon;
        private TextWatcher searchWatcher;
        private String lastRawContent;
        private boolean hasRenderedContent;
        private String lastFileRevision;
        private String lastActivitySnapshot;
        private long lastActivityAt;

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
            textState = item.findViewById(R.id.text_state);
            stateAnimation = item.findViewById(R.id.animation_state);
            buttonRemove = item.findViewById(R.id.button_remove);
            buttonEdit = item.findViewById(R.id.button_edit);
            buttonClean = item.findViewById(R.id.button_clean);
            inputSearch = item.findViewById(R.id.input_search);
            scrollLog = item.findViewById(R.id.scroll_log);
            logPanelToggle = item.findViewById(R.id.log_panel_toggle);
            logPanelContent = item.findViewById(R.id.log_panel_content);
            logPanelExpandIcon = item.findViewById(R.id.icon_log_panel_expand);
            PressFeedback.attach(buttonRemove);
            PressFeedback.attach(buttonEdit);
            PressFeedback.attach(buttonClean);
            PressFeedback.attach(logPanelToggle);
            scrollLog.setOnTouchListener((view, event) -> {
                ViewParentRequest.disallow(view, event);
                return false;
            });
        }

        void bind(Script log) {
            handler.removeCallbacks(refresh);
            resetRenderedContent();
            textName.setText(log.name);
            boolean logPanelExpanded = expandedLogPanels.contains(log.id);
            logPanelContent.setVisibility(logPanelExpanded ? View.VISIBLE : View.GONE);
            logPanelExpandIcon.setImageResource(logPanelExpanded
                ? R.drawable.ic_chevron_up : R.drawable.ic_chevron_down);
            logPanelToggle.setOnClickListener(v -> {
                boolean expanded = expandedLogPanels.contains(log.id);
                if (expanded) expandedLogPanels.remove(log.id);
                else expandedLogPanels.add(log.id);
                logPanelContent.setVisibility(expanded ? View.GONE : View.VISIBLE);
                logPanelExpandIcon.setImageResource(expanded
                    ? R.drawable.ic_chevron_down : R.drawable.ic_chevron_up);
                logPanelExpandIcon.setContentDescription(itemView.getContext().getString(
                    expanded ? R.string.expand_log_panel : R.string.collapse_log_panel));
            });
            textStatus.setText(LogTailer.displayName(itemView.getContext(), android.net.Uri.parse(log.logUri)));
            String formatLine = itemView.getContext().getString(R.string.label_format_value, LogFormat.label(log.format));
            SpannableString styledFormat = new SpannableString(formatLine);
            int formatLabelEnd = formatLine.indexOf(':') + 1;
            styledFormat.setSpan(new ForegroundColorSpan(ContextCompat.getColor(
                itemView.getContext(), R.color.obsidian_text_secondary)), 0, formatLabelEnd,
                Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            styledFormat.setSpan(new ForegroundColorSpan(ContextCompat.getColor(
                itemView.getContext(), R.color.obsidian_text_primary)), formatLabelEnd + 1,
                styledFormat.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            textFormat.setText(styledFormat);
            if (searchWatcher != null) inputSearch.removeTextChangedListener(searchWatcher);
            inputSearch.setText("");
            buttonEdit.setOnClickListener(v -> listener.onEdit(log));
            buttonClean.setOnClickListener(v -> listener.onClean(log));
            buttonRemove.setOnClickListener(v -> {
                int pos = getBindingAdapterPosition();
                if (pos != RecyclerView.NO_POSITION) listener.onRemove(scripts.get(pos), pos);
            });
            searchWatcher = new TextWatcher() {
                @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
                @Override public void onTextChanged(CharSequence s, int start, int before, int count) { refreshLog(log); }
                @Override public void afterTextChanged(Editable e) {}
            };
            inputSearch.addTextChangedListener(searchWatcher);
            refreshLog(log);
            handler.postDelayed(refresh, 2000);
        }

        private void resetRenderedContent() {
            stopStateAnimation();
            lastRawContent = null;
            hasRenderedContent = false;
            lastFileRevision = null;
            lastActivitySnapshot = null;
            lastActivityAt = 0L;
        }

        private void refreshLog(Script log) {
            String query = inputSearch.getText().toString();
            String content = LogTailer.search(itemView.getContext(), log.logUri, query, 100, 10000);
            String revision = LogTailer.fileRevision(itemView.getContext(), log.logUri);
            String activitySnapshot = revision.isEmpty()
                ? LogTailer.tail(itemView.getContext(), log.logUri, 60, 6000) : null;
            long now = System.currentTimeMillis();

            if (lastActivityAt == 0L) {
                long modified = LogTailer.lastModified(itemView.getContext(), log.logUri);
                lastActivityAt = modified > 0L && modified <= now ? modified : now;
                lastFileRevision = revision;
                lastActivitySnapshot = activitySnapshot;
            } else if ((!revision.isEmpty() && isAppendOrRewrite(lastFileRevision, revision)) ||
                    (revision.isEmpty() && !Objects.equals(activitySnapshot, lastActivitySnapshot))) {
                lastActivityAt = now;
                lastFileRevision = revision;
                lastActivitySnapshot = activitySnapshot;
            } else if (!revision.isEmpty() && !Objects.equals(revision, lastFileRevision)) {
                // A size decrease is a truncate/clean operation, not fresh script output.
                lastFileRevision = revision;
            }
            updateExecutionState(log, now);

            // Compare source content, not the formatted TextView. Markdown and JSON
            // rendering may change presentation without changing the underlying file.
            if (hasRenderedContent && Objects.equals(content, lastRawContent)) return;
            lastRawContent = content;
            hasRenderedContent = true;

            String next = content == null
                ? (query.trim().isEmpty() ? itemView.getContext().getString(R.string.log_empty)
                    : itemView.getContext().getString(R.string.search_no_results))
                : content;

            boolean wasAtBottom = scrollLog.getChildAt(0) == null ||
                scrollLog.getChildAt(0).getBottom() <= scrollLog.getScrollY() + scrollLog.getHeight() + 8;
            int defaultColor = ContextCompat.getColor(itemView.getContext(), R.color.obsidian_text_primary);
            CharSequence rendered = LogFormatRenderer.render(next, log.format, defaultColor);
            String term = query.trim();
            if (!term.isEmpty() && content != null) {
                SpannableString highlighted = new SpannableString(rendered);
                String haystack = rendered.toString().toLowerCase(Locale.ROOT);
                String needle = term.toLowerCase(Locale.ROOT);
                int index = 0;
                while ((index = haystack.indexOf(needle, index)) >= 0) {
                    int end = index + needle.length();
                    highlighted.setSpan(new BackgroundColorSpan(0xFF66521A), index, end,
                        Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                    highlighted.setSpan(new ForegroundColorSpan(0xFFFFE7A3), index, end,
                        Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                    highlighted.setSpan(new StyleSpan(Typeface.BOLD), index, end,
                        Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                    index = end;
                }
                textLog.setText(highlighted);
            } else {
                textLog.setText(rendered);
            }
            textLog.post(() -> {
                int minHeight = dp(42);
                int maxHeight = dp(290);
                int contentHeight = textLog.getLineCount() * textLog.getLineHeight()
                    + textLog.getPaddingTop() + textLog.getPaddingBottom() + dp(20);
                ViewGroup.LayoutParams params = scrollLog.getLayoutParams();
                params.height = Math.min(maxHeight, Math.max(minHeight, contentHeight));
                scrollLog.setLayoutParams(params);
                if (wasAtBottom) scrollLog.post(() -> scrollLog.fullScroll(View.FOCUS_DOWN));
            });
        }



        private boolean isAppendOrRewrite(String previous, String current) {
            if (previous == null || previous.isEmpty()) return false;
            try {
                String[] oldParts = previous.split(":", -1);
                String[] newParts = current.split(":", -1);
                long oldModified = Long.parseLong(oldParts[0]);
                long oldSize = Long.parseLong(oldParts[1]);
                long newModified = Long.parseLong(newParts[0]);
                long newSize = Long.parseLong(newParts[1]);
                return newSize > oldSize || (newSize == oldSize && newModified > oldModified);
            } catch (Exception ignored) {
                return !Objects.equals(previous, current);
            }
        }

        private void updateExecutionState(Script log, long now) {
            boolean configured = log.inactivityTimeoutMinutes > 0;
            boolean alive = configured && now - lastActivityAt < log.inactivityTimeoutMinutes * 60_000L;
            String value = !configured
                ? itemView.getContext().getString(R.string.state_not_configured_value)
                : itemView.getContext().getString(alive
                    ? R.string.state_in_execution_value : R.string.state_dead_value);

            String label = itemView.getContext().getString(R.string.state_label);
            SpannableString styled = new SpannableString(label + " " + value);
            int labelColor = ContextCompat.getColor(itemView.getContext(), R.color.obsidian_text_secondary);
            styled.setSpan(new ForegroundColorSpan(labelColor), 0, label.length(),
                Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            int valueColor = ContextCompat.getColor(itemView.getContext(),
                !configured ? R.color.obsidian_text_secondary
                    : (alive ? R.color.obsidian_success : R.color.obsidian_danger));
            styled.setSpan(new ForegroundColorSpan(valueColor), label.length() + 1, styled.length(),
                Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            textState.setText(styled);

            if (alive) {
                stateAnimation.startAnimating();
            } else {
                stopStateAnimation();
            }
        }

        private void stopStateAnimation() {
            if (stateAnimation != null) {
                stateAnimation.stopAnimating();
            }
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
