package com.svedentsov.qa.iam.application;

import java.util.Locale;
import java.util.Set;

public class IamPasswordPolicy {

    private static final int MIN_LENGTH = 15;
    private static final int MAX_LENGTH = 256;
    private static final Set<String> DENIED_PASSWORDS = Set.of(
            "passwordpassword",
            "password123456",
            "qwertyqwertyqwerty",
            "123456789012345",
            "111111111111111",
            "letmeinletmein",
            "welcome123456789",
            "adminadminadmin"
    );

    public void validate(String password, String username, String email) {
        if (password == null) {
            throw invalid();
        }
        int[] codePoints = password.codePoints().toArray();
        if (codePoints.length < MIN_LENGTH || codePoints.length > MAX_LENGTH) {
            throw invalid();
        }
        boolean hasVisibleCharacter = false;
        for (int codePoint : codePoints) {
            if (Character.isISOControl(codePoint)) {
                throw invalid();
            }
            hasVisibleCharacter |= !Character.isWhitespace(codePoint);
        }
        if (!hasVisibleCharacter) {
            throw invalid();
        }

        String folded = password.toLowerCase(Locale.ROOT);
        String canonical = folded.codePoints()
                .filter(Character::isLetterOrDigit)
                .collect(StringBuilder::new, StringBuilder::appendCodePoint, StringBuilder::append)
                .toString();
        if (DENIED_PASSWORDS.contains(canonical) || codePointsAllEqual(codePoints)) {
            throw invalid();
        }
        if (username != null && username.length() >= 3
                && folded.contains(username.toLowerCase(Locale.ROOT))) {
            throw invalid();
        }
        if (email != null) {
            String localPart = email.substring(0, Math.max(0, email.indexOf('@')));
            if (localPart.length() >= 3 && folded.contains(localPart.toLowerCase(Locale.ROOT))) {
                throw invalid();
            }
        }
    }

    public void validateBootstrap(
            String password,
            String username,
            String email,
            boolean allowInsecureLocalDefault
    ) {
        if (allowInsecureLocalDefault && "admin".equals(username) && "admin".equals(password)) {
            return;
        }
        validate(password, username, email);
    }

    private boolean codePointsAllEqual(int[] codePoints) {
        int first = codePoints[0];
        for (int index = 1; index < codePoints.length; index++) {
            if (codePoints[index] != first) {
                return false;
            }
        }
        return true;
    }

    private IamValidationException invalid() {
        return new IamValidationException(
                "IAM_PASSWORD_POLICY_VIOLATION",
                "Используйте 15–256 Unicode-символов; пароль не должен быть распространенным или содержать логин/email"
        );
    }
}
