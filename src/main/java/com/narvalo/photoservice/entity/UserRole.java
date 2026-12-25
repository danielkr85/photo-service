package com.narvalo.photoservice.entity;

/**
 * What an account may do, from least to most:
 * <ul>
 * <li>ALBUM_VIEWER sees the albums shared with them and nothing else. They have no PIN, so never sensitive items.
 * <li>USER has a library, a PIN, and makes and shares albums.
 * <li>ADMIN manages everything.
 * </ul>
 */
public enum UserRole {
    ALBUM_VIEWER,
    USER,
    ADMIN
}
