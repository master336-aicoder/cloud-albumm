package com.cloudalbum.acc.domain;

import java.util.EnumSet;
import java.util.Set;

public enum Permission {
    VIEW, DOWNLOAD, UPLOAD, EDIT_META, DELETE_ASSET, MANAGE_ALBUM,
    CREATE_SHARE, MANAGE_STORAGE, MANAGE_USER, MANAGE_SYSTEM;

    public static Set<Permission> of(Role role) {
        return switch (role) {
            case OWNER, ADMIN -> EnumSet.allOf(Permission.class);
            case EDITOR -> EnumSet.of(VIEW, DOWNLOAD, UPLOAD, EDIT_META, DELETE_ASSET, MANAGE_ALBUM, CREATE_SHARE);
            case VIEWER -> EnumSet.of(VIEW, DOWNLOAD);
            case GUEST -> EnumSet.noneOf(Permission.class);
        };
    }
}