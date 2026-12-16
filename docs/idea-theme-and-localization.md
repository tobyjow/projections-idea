# IDEA theme and localization

The plugin is unofficial. Its UI does not include links to the upstream gallery, docs, source or examples. The existing license notices remain in the distribution. Refresh has its own toolbar button; the local browser button appears only when a graph exists. Spring view setup lives in Service registrations.

Messages are bundled in English and Simplified Chinese and selected via IntelliJ's UI locale. The chart viewer's common controls are translated without translating repository identifiers, commit subjects or raw tool diagnostics. The viewer is local and uses the IDEA editor canvas, component colors and VCS change colors. The host sends the IDEA palette to the upstream renderer, and applies it to chart toolbars, the viewport, scrollbars and sandboxed renderer frames. Its root declares the active color scheme (following Modern Web Guidance). IDEA look-and-feel changes reload the themed preview from the existing comparison, without recomputing Git snapshots.

Java source-import and Maven declaration graphs are supported. The Data model projection requires a supported schema such as annotated JPA entities; MyBatis mapper files alone are not a schema. In the reported checkout the read-only check found MyBatis usage and no javax/jakarta persistence imports.

Verified with the IDEA sandbox (native navigation removed, direct refresh visible, Java render and MyBatis explanation), Chromium (Simplified Chinese/dark and English/light), and the distribution smoke test.
