package com.cloudalbum.system.bootstrap;

/** 日志/摘要中只出现该别名，禁止输出真实路径。 */
public final class LibraryRootAlias {

    public static final String ALIAS = "<local-library-root>";

    private LibraryRootAlias() {
    }

    public static String describe(String state) {
        return ALIAS + " (" + state + ")";
    }
}