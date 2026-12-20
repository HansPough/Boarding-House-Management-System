package com.example.systempractice;

import java.util.EnumSet;
import java.util.Set;

/** The signed-in account's role and what it may do. Always read fresh from the database. */
public record Access(AccountService.Role role, Set<Permission> permissions) {
    static Access of(AccountService.Role role, String storedPermissions) {
        return switch (role) {
            case ADMIN, MANAGER -> new Access(role, EnumSet.allOf(Permission.class));
            case STAFF -> new Access(role, Permission.parse(storedPermissions));
            case TENANT -> new Access(role, EnumSet.noneOf(Permission.class));
        };
    }
    public boolean has(Permission permission) { return permissions.contains(permission); }
    public boolean isStaff() { return role.isStaff(); }
    public boolean isAdmin() { return role == AccountService.Role.ADMIN; }
}
