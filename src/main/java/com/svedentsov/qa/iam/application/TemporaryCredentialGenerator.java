package com.svedentsov.qa.iam.application;

import java.security.SecureRandom;

public class TemporaryCredentialGenerator {

    private static final char[] UPPER = "ABCDEFGHJKLMNPQRSTUVWXYZ".toCharArray();
    private static final char[] LOWER = "abcdefghijkmnopqrstuvwxyz".toCharArray();
    private static final char[] DIGITS = "23456789".toCharArray();
    private static final char[] SYMBOLS = "!@#$%*-_=+".toCharArray();
    private static final char[] ALL = (
            new String(UPPER) + new String(LOWER) + new String(DIGITS) + new String(SYMBOLS)
    ).toCharArray();

    private final SecureRandom random;

    public TemporaryCredentialGenerator() {
        this(new SecureRandom());
    }

    TemporaryCredentialGenerator(SecureRandom random) {
        this.random = random;
    }

    public String generate() {
        char[] credential = new char[24];
        credential[0] = pick(UPPER);
        credential[1] = pick(LOWER);
        credential[2] = pick(DIGITS);
        credential[3] = pick(SYMBOLS);
        for (int index = 4; index < credential.length; index++) {
            credential[index] = pick(ALL);
        }
        for (int index = credential.length - 1; index > 0; index--) {
            int swapWith = random.nextInt(index + 1);
            char current = credential[index];
            credential[index] = credential[swapWith];
            credential[swapWith] = current;
        }
        return new String(credential);
    }

    private char pick(char[] alphabet) {
        return alphabet[random.nextInt(alphabet.length)];
    }
}
