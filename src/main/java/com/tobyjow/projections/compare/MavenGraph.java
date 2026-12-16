package com.tobyjow.projections.compare;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.intellij.openapi.progress.ProgressIndicator;
import com.tobyjow.projections.git.GitSources;
import com.tobyjow.projections.i18n.ProjectionMessages;
import java.io.IOException;
import java.io.StringReader;
import java.nio.file.Path;
import java.util.TreeMap;
import javax.xml.XMLConstants;
import javax.xml.parsers.DocumentBuilderFactory;
import org.w3c.dom.Element;
import org.w3c.dom.Node;
import org.xml.sax.InputSource;

final class MavenGraph {
    private MavenGraph() {}

    record Models(JsonObject before, JsonObject after) {}

    static Path compare(Path root, RevisionRange selection, Path directory, ProgressIndicator indicator) throws Exception {
        Models models = readModels(root, selection, directory.resolve("cli.log"), indicator);
        return GraphDocuments.render(directory, models.before(), models.after(),
                "maven-dependencies", "Maven dependencies (declared)", "dependencies", indicator);
    }

    static Models readModels(Path root, RevisionRange selection, Path log, ProgressIndicator indicator) throws Exception {
        String before = GitSources.revision(root, selection.before(), log, indicator);
        var oldPom = GitSources.blob(root, before, "pom.xml", log, indicator);
        var newPom = selection.includesWorkingTree()
                ? GitSources.workingBlob(root, "pom.xml")
                : GitSources.blob(root, GitSources.revision(root, selection.after(), log, indicator),
                        "pom.xml", log, indicator);
        if (oldPom.isEmpty() && newPom.isEmpty()) {
            throw new IOException(ProjectionMessages.text("maven.no.pom.range"));
        }
        var oldModel = oldPom.isPresent() ? extract(oldPom.get()) : GraphDocuments.graph(new JsonArray(), new JsonArray());
        var newModel = newPom.isPresent() ? extract(newPom.get()) : GraphDocuments.graph(new JsonArray(), new JsonArray());
        return new Models(oldModel, newModel);
    }

    static JsonObject extract(String xml) throws Exception {
        var factory = DocumentBuilderFactory.newDefaultInstance();
        factory.setNamespaceAware(true);
        factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
        factory.setFeature(XMLConstants.FEATURE_SECURE_PROCESSING, true);
        factory.setAttribute(XMLConstants.ACCESS_EXTERNAL_DTD, "");
        factory.setAttribute(XMLConstants.ACCESS_EXTERNAL_SCHEMA, "");
        var root = factory.newDocumentBuilder().parse(new InputSource(new StringReader(xml))).getDocumentElement();
        if (!"project".equals(root.getLocalName())) throw new IOException("Not a Maven POM.");
        var module = text(root, "artifactId", "project");
        var entities = new JsonArray();
        var relations = new JsonArray();
        entities.add(entity("maven:root", "module", module, text(root, "version", "")));
        var deps = new TreeMap<String, Element>();
        var dependencies = child(root, "dependencies");
        if (dependencies != null) {
            for (Node node = dependencies.getFirstChild(); node != null; node = node.getNextSibling()) {
                if (node instanceof Element dep && "dependency".equals(dep.getLocalName())) {
                    String group = text(dep, "groupId", "");
                    String artifact = text(dep, "artifactId", "");
                    if (!group.isBlank() && !artifact.isBlank()) {
                        String coordinate = group + ":" + artifact + ":" + text(dep, "type", "jar")
                                + ":" + text(dep, "classifier", "");
                        deps.put(coordinate, dep);
                    }
                }
            }
        }
        deps.forEach((coordinate, dep) -> {
            String id = "maven:dependency:" + coordinate;
            String version = text(dep, "version", "");
            var item = entity(id, "package", text(dep, "artifactId", ""), version);
            item.getAsJsonObject("data").addProperty("groupId", text(dep, "groupId", ""));
            entities.add(item);
            var edge = new JsonObject();
            edge.addProperty("id", "depends:" + coordinate);
            edge.addProperty("kind", "depends on");
            edge.addProperty("from", "maven:root");
            edge.addProperty("to", id);
            var data = new JsonObject();
            data.addProperty("scope", text(dep, "scope", "compile"));
            data.addProperty("optional", text(dep, "optional", "false"));
            edge.add("data", data);
            relations.add(edge);
        });
        return GraphDocuments.graph(entities, relations);
    }

    private static JsonObject entity(String id, String kind, String label, String version) {
        var object = new JsonObject();
        object.addProperty("id", id);
        object.addProperty("kind", kind);
        object.addProperty("label", label);
        var details = new JsonObject();
        if (!version.isBlank()) details.addProperty("version", version);
        object.add("data", details);
        return object;
    }

    private static Element child(Element element, String name) {
        for (Node node = element.getFirstChild(); node != null; node = node.getNextSibling()) {
            if (node instanceof Element item && name.equals(item.getLocalName())) return item;
        }
        return null;
    }

    private static String text(Element element, String name, String fallback) {
        Element item = child(element, name);
        return item == null || item.getTextContent().isBlank() ? fallback : item.getTextContent().strip();
    }
}
