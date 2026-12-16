package com.tobyjow.projections.i18n;

import com.intellij.DynamicBundle;
import java.util.Locale;

public final class ProjectionMessages extends DynamicBundle {
    private static final ProjectionMessages BUNDLE = new ProjectionMessages();

    private ProjectionMessages() { super(ProjectionMessages.class, "messages.ProjectionsBundle"); }

    public static String text(String key, Object... arguments) { return BUNDLE.getMessage(key, arguments); }

    public static boolean chinese() { return Locale.CHINESE.getLanguage().equals(DynamicBundle.getLocale().getLanguage()); }
}
