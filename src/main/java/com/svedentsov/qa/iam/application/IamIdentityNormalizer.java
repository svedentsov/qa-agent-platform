package com.svedentsov.qa.iam.application;

import java.net.IDN;
import java.text.Normalizer;
import java.util.Locale;
import java.util.regex.Pattern;

public class IamIdentityNormalizer {

    private static final Pattern USERNAME = Pattern.compile("[\\p{L}\\p{N}._@+-]{3,100}");
    private static final Pattern EMAIL_LOCAL = Pattern.compile("[A-Za-z0-9.!#$%&'*+/=?^_`{|}~-]{1,64}");

    public String normalizeUsername(String username) {
        String value = normalizedText(username, "username");
        if (!USERNAME.matcher(value).matches() || value.codePoints().anyMatch(this::unsafeCodePoint)) {
            throw new IamValidationException("IAM_USERNAME_INVALID", "Недопустимое имя пользователя");
        }
        return value.toLowerCase(Locale.ROOT);
    }

    public String normalizeEmail(String email) {
        String value = normalizedText(email, "email");
        int separator = value.lastIndexOf('@');
        if (separator <= 0 || separator == value.length() - 1) {
            throw new IamValidationException("IAM_EMAIL_INVALID", "Недопустимый email");
        }
        String local = value.substring(0, separator);
        String domain;
        try {
            domain = IDN.toASCII(value.substring(separator + 1), IDN.USE_STD3_ASCII_RULES);
        } catch (IllegalArgumentException exception) {
            throw new IamValidationException("IAM_EMAIL_INVALID", "Недопустимый email");
        }
        if (!EMAIL_LOCAL.matcher(local).matches()
                || domain.length() > 253
                || !domain.contains(".")
                || domain.startsWith(".")
                || domain.endsWith(".")) {
            throw new IamValidationException("IAM_EMAIL_INVALID", "Недопустимый email");
        }
        return (local + '@' + domain).toLowerCase(Locale.ROOT);
    }

    public String normalizeDisplayName(String displayName) {
        String value = normalizedText(displayName, "displayName");
        if (value.length() > 200 || value.codePoints().anyMatch(Character::isISOControl)) {
            throw new IamValidationException("IAM_DISPLAY_NAME_INVALID", "Недопустимое отображаемое имя");
        }
        return value;
    }

    public String normalizeLogin(String login) {
        String value = normalizedText(login, "login");
        if (value.contains("@")) {
            try {
                return normalizeEmail(value);
            } catch (IamValidationException notAnEmail) {
                // Usernames may contain '@' without being a deliverable email address.
            }
        }
        return normalizeUsername(value);
    }

    private String normalizedText(String value, String field) {
        if (value == null) {
            throw new IamValidationException("IAM_" + field.toUpperCase(Locale.ROOT) + "_REQUIRED",
                    field + " is required");
        }
        String normalized = Normalizer.normalize(value, Normalizer.Form.NFC).strip();
        if (normalized.isEmpty()) {
            throw new IamValidationException("IAM_" + field.toUpperCase(Locale.ROOT) + "_REQUIRED",
                    field + " is required");
        }
        return normalized;
    }

    private boolean unsafeCodePoint(int codePoint) {
        return Character.isISOControl(codePoint) || Character.isWhitespace(codePoint);
    }
}
