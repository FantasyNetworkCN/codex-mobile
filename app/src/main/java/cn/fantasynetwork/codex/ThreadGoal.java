package cn.fantasynetwork.codex;

import org.json.JSONObject;

final class ThreadGoal {
    static final String ACTIVE = "active";
    static final String PAUSED = "paused";
    static final String COMPLETE = "complete";
    static final String BLOCKED = "blocked";
    static final String STALLED = "stalled";

    final String objective;
    final String status;
    final String summary;
    final long updatedAt;

    ThreadGoal(String objective, String status, String summary, long updatedAt) {
        this.objective = objective == null ? "" : objective.trim();
        this.status = normalizedStatus(status);
        this.summary = summary == null ? "" : summary.trim();
        this.updatedAt = updatedAt <= 0 ? System.currentTimeMillis() : updatedAt;
    }

    boolean isActive() {
        return ACTIVE.equals(status);
    }

    boolean isPaused() {
        return PAUSED.equals(status);
    }

    ThreadGoal withStatus(String newStatus, String newSummary) {
        return new ThreadGoal(objective, newStatus, newSummary, System.currentTimeMillis());
    }

    JSONObject toJson() {
        try {
            return new JSONObject()
                    .put("objective", objective)
                    .put("status", status)
                    .put("summary", summary)
                    .put("updated_at", updatedAt);
        } catch (Exception ignored) {
            return new JSONObject();
        }
    }

    static ThreadGoal fromJson(JSONObject json) {
        if (json == null) {
            return null;
        }
        String objective = json.optString("objective").trim();
        if (objective.isEmpty()) {
            return null;
        }
        return new ThreadGoal(
                objective,
                json.optString("status"),
                json.optString("summary"),
                json.optLong("updated_at")
        );
    }

    private static String normalizedStatus(String status) {
        if (PAUSED.equals(status)
                || COMPLETE.equals(status)
                || BLOCKED.equals(status)
                || STALLED.equals(status)) {
            return status;
        }
        return ACTIVE;
    }
}
