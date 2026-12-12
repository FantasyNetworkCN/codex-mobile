package cn.fantasynetwork.codex;

import android.util.Base64;

import org.json.JSONObject;

import java.nio.charset.StandardCharsets;

final class AuthSession {
    final String accessToken;
    final String refreshToken;
    final String idToken;
    final String accountId;
    final String email;
    final String planType;
    final long expiresAt;

    AuthSession(
            String accessToken,
            String refreshToken,
            String idToken,
            String accountId,
            String email,
            String planType,
            long expiresAt
    ) {
        this.accessToken = accessToken;
        this.refreshToken = refreshToken;
        this.idToken = idToken;
        this.accountId = accountId;
        this.email = email;
        this.planType = planType;
        this.expiresAt = expiresAt;
    }

    static AuthSession fromTokenResponse(JSONObject response, AuthSession previous) {
        String accessToken = response.optString(
                "access_token",
                previous == null ? "" : previous.accessToken
        );
        String refreshToken = response.optString(
                "refresh_token",
                previous == null ? "" : previous.refreshToken
        );
        String idToken = response.optString(
                "id_token",
                previous == null ? "" : previous.idToken
        );
        if (accessToken.isEmpty()) {
            throw new IllegalArgumentException("登录响应缺少访问令牌");
        }

        JwtClaims accessClaims = JwtClaims.parse(accessToken);
        JwtClaims idClaims = JwtClaims.parse(idToken);
        String accountId = firstNonEmpty(
                accessClaims.accountId,
                idClaims.accountId,
                previous == null ? null : previous.accountId
        );
        String email = firstNonEmpty(
                idClaims.email,
                accessClaims.email,
                previous == null ? null : previous.email
        );
        String planType = firstNonEmpty(
                idClaims.planType,
                accessClaims.planType,
                previous == null ? null : previous.planType
        );
        long expiresAt = accessClaims.expiresAt > 0
                ? accessClaims.expiresAt
                : System.currentTimeMillis() / 1000L + response.optLong("expires_in", 3600L);

        return new AuthSession(
                accessToken,
                refreshToken,
                idToken,
                nullToEmpty(accountId),
                nullToEmpty(email),
                nullToEmpty(planType),
                expiresAt
        );
    }

    static AuthSession fromStoredJson(String value) {
        if (value == null || value.isEmpty()) {
            return null;
        }
        try {
            JSONObject json = new JSONObject(value);
            return new AuthSession(
                    json.getString("access_token"),
                    json.optString("refresh_token"),
                    json.optString("id_token"),
                    json.optString("account_id"),
                    json.optString("email"),
                    json.optString("plan_type"),
                    json.optLong("expires_at")
            );
        } catch (Exception ignored) {
            return null;
        }
    }

    JSONObject toStoredJson() {
        try {
            return new JSONObject()
                    .put("access_token", accessToken)
                    .put("refresh_token", refreshToken)
                    .put("id_token", idToken)
                    .put("account_id", accountId)
                    .put("email", email)
                    .put("plan_type", planType)
                    .put("expires_at", expiresAt);
        } catch (Exception error) {
            throw new IllegalStateException(error);
        }
    }

    private static String firstNonEmpty(String... values) {
        for (String value : values) {
            if (value != null && !value.isEmpty()) {
                return value;
            }
        }
        return "";
    }

    private static String nullToEmpty(String value) {
        return value == null ? "" : value;
    }

    private static final class JwtClaims {
        String accountId = "";
        String email = "";
        String planType = "";
        long expiresAt;

        static JwtClaims parse(String token) {
            JwtClaims claims = new JwtClaims();
            if (token == null || token.isEmpty()) {
                return claims;
            }
            try {
                String[] segments = token.split("\\.", 3);
                if (segments.length < 2) {
                    return claims;
                }
                byte[] payload = Base64.decode(
                        segments[1],
                        Base64.URL_SAFE | Base64.NO_PADDING | Base64.NO_WRAP
                );
                JSONObject json = new JSONObject(new String(payload, StandardCharsets.UTF_8));
                claims.expiresAt = json.optLong("exp");
                claims.email = firstNonEmpty(
                        json.optString("email"),
                        optNestedString(json, "https://api.openai.com/profile", "email")
                );
                claims.accountId = optNestedString(
                        json,
                        "https://api.openai.com/auth",
                        "chatgpt_account_id"
                );
                claims.planType = optNestedString(
                        json,
                        "https://api.openai.com/auth",
                        "chatgpt_plan_type"
                );
            } catch (Exception ignored) {
                // Claims are display metadata only. Token validation remains server-side.
            }
            return claims;
        }

        private static String optNestedString(JSONObject json, String objectName, String key) {
            JSONObject nested = json.optJSONObject(objectName);
            return nested == null ? "" : nested.optString(key);
        }
    }
}
