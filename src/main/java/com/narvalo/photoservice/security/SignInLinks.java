package com.narvalo.photoservice.security;

import java.security.SecureRandom;
import java.util.HexFormat;

/**
 * Generates the secret part of personal sign-in links, and the hash under which it is stored.
 */
public final class SignInLinks {

    private static final SecureRandom RANDOM = new SecureRandom();
    private static final int TOKEN_BYTES = 24;

    private SignInLinks() {}

    /**
     * @return a new random 192-bit token in lower-case hex: messengers leave such a link whole, while they may cut off
     *         or format the "-" and "_" of Base64
     */
    public static String generate() {
        byte[] bytes = new byte[TOKEN_BYTES];
        RANDOM.nextBytes(bytes);
        return HexFormat.of().formatHex(bytes);
    }

    /** @return the lower-case hex SHA-256 of {@code token}, as stored in the database */
    public static String hash(String token) {
        return RefreshTokens.hash(token);
    }
}
