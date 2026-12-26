package dev.wasdevv.crew.web.view;

public final class TypedText {

    private TypedText() {}

    public static String normalize(String typed) {
        return typed == null ? "" : typed.replace("\r\n", "\n").replace('\r', '\n').replace("\u0000", "").strip();
    }
}
