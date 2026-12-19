package com.narvalo.photoservice.entity;

/**
 * Application-wide role of a user. ADMIN can manage users; everything else is open to any authenticated user.
 */
public enum UserRole {
    USER,
    ADMIN
}
