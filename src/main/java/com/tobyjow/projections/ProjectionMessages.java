package com.tobyjow.projections;

import com.intellij.DynamicBundle;
import java.util.Locale;

final class ProjectionMessages extends DynamicBundle {
    private static final ProjectionMessages BUNDLE = new ProjectionMessages();

    private ProjectionMessages() { super("messages.ProjectionsBundle"); }

    static String text(String key, Object... arguments) { return BUNDLE.getMessage(key, arguments); }

    static boolean chinese() { return Locale.CHINESE.getLanguage().equals(DynamicBundle.getLocale().getLanguage()); }
}
