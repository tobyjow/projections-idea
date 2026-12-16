package com.tobyjow.projections;

import com.intellij.openapi.Disposable;
import com.intellij.openapi.util.Disposer;
import com.intellij.ui.jcef.JBCefApp;
import com.intellij.ui.jcef.JBCefBrowser;

import javax.swing.JComponent;
import java.nio.file.Path;
import java.util.function.Consumer;

final class EmbeddedPreview {
    private EmbeddedPreview() {}

    static Consumer<Path> create(Disposable parent, Consumer<JComponent> addComponent) {
        if (!JBCefApp.isSupported()) return null;
        var browser = new JBCefBrowser();
        Disposer.register(parent, browser);
        addComponent.accept(browser.getComponent());
        return file -> browser.loadURL(file.toUri().toASCIIString());
    }
}
