package io.github.brunocorreiadev.docgen.backend.knowledge;

import io.github.brunocorreiadev.docgen.backend.knowledge.Manifest.Declared;
import java.io.IOException;
import java.io.StringReader;
import java.util.ArrayList;
import java.util.List;
import javax.xml.XMLConstants;
import javax.xml.parsers.DocumentBuilder;
import javax.xml.parsers.DocumentBuilderFactory;
import javax.xml.parsers.ParserConfigurationException;
import org.w3c.dom.Element;
import org.w3c.dom.Node;
import org.xml.sax.ErrorHandler;
import org.xml.sax.InputSource;
import org.xml.sax.SAXException;
import org.xml.sax.SAXParseException;

/**
 * Reads a {@code pom.xml}. Versions stay as declared: what a parent, a BOM or a property would
 * resolve is known only to Maven, and DocGen does not run it (D-46).
 */
final class MavenManifest {

  /** Turns parse errors into exceptions; the JDK's default handler prints them to the terminal. */
  private static final ErrorHandler STRICT =
      new ErrorHandler() {
        @Override
        public void warning(SAXParseException e) {}

        @Override
        public void error(SAXParseException e) throws SAXException {
          throw e;
        }

        @Override
        public void fatalError(SAXParseException e) throws SAXException {
          throw e;
        }
      };

  private MavenManifest() {}

  static Manifest read(String content) throws ManifestException {
    Element project = parse(content);
    if (!"project".equals(project.getLocalName())) {
      throw new ManifestException("the root element is not <project>");
    }
    Element parent = child(project, "parent");
    String group = text(project, "groupId");
    if (group == null) {
      group = text(parent, "groupId");
    }
    String artifact = text(project, "artifactId");
    String version = text(project, "version");
    if (version == null) {
      version = text(parent, "version");
    }

    List<Declared> dependencies = new ArrayList<>();
    if (parent != null && text(parent, "artifactId") != null) {
      dependencies.add(
          new Declared(
              coordinates(text(parent, "groupId"), text(parent, "artifactId")),
              text(parent, "version"),
              "parent"));
    }
    for (Element dependency : children(child(project, "dependencies"), "dependency")) {
      String name = text(dependency, "artifactId");
      if (name == null) {
        continue;
      }
      String owner = text(dependency, "groupId");
      if (owner != null && (owner.equals("${project.groupId}") || owner.equals("${groupId}"))) {
        owner = group;
      }
      String scope = text(dependency, "scope");
      dependencies.add(
          new Declared(
              coordinates(owner, name),
              text(dependency, "version"),
              scope == null ? "compile" : scope));
    }

    List<String> modules = new ArrayList<>(modules(project));
    // Modules of a profile exist in the repository whether or not the profile is active.
    Element profiles = child(project, "profiles");
    for (Element profile : children(profiles, "profile")) {
      modules.addAll(modules(profile));
    }
    return new Manifest(
        artifact == null ? null : coordinates(group, artifact),
        version,
        dependencies,
        modules,
        parentPath(parent),
        List.of(),
        profiles != null);
  }

  /** {@code relativePath} defaults to {@code ../pom.xml}; written empty, it means "not here". */
  private static String parentPath(Element parent) {
    if (parent == null) {
      return null;
    }
    if (child(parent, "relativePath") == null) {
      return "../pom.xml";
    }
    String path = text(parent, "relativePath");
    if (path == null) {
      return null;
    }
    return path.endsWith(".xml") ? path : path + "/pom.xml";
  }

  /** {@code <modules>}, and {@code <subprojects>}, its name since Maven 4. */
  private static List<String> modules(Element owner) {
    List<String> found = new ArrayList<>();
    for (String[] names : new String[][] {{"modules", "module"}, {"subprojects", "subproject"}}) {
      for (Element module : children(child(owner, names[0]), names[1])) {
        String path = ownText(module);
        if (path != null) {
          found.add(path);
        }
      }
    }
    return found;
  }

  private static String coordinates(String group, String artifact) {
    return group == null ? artifact : group + ":" + artifact;
  }

  private static Element parse(String content) throws ManifestException {
    try {
      DocumentBuilderFactory factory = DocumentBuilderFactory.newDefaultInstance();
      factory.setNamespaceAware(true);
      factory.setFeature(XMLConstants.FEATURE_SECURE_PROCESSING, true);
      // Without a DTD there is nothing to expand or to fetch: no entity bomb, no external entity.
      factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
      factory.setAttribute(XMLConstants.ACCESS_EXTERNAL_DTD, "");
      factory.setAttribute(XMLConstants.ACCESS_EXTERNAL_SCHEMA, "");
      factory.setXIncludeAware(false);
      factory.setExpandEntityReferences(false);
      DocumentBuilder builder = factory.newDocumentBuilder();
      builder.setErrorHandler(STRICT);
      return builder.parse(new InputSource(new StringReader(content))).getDocumentElement();
    } catch (SAXParseException e) {
      throw new ManifestException("not valid XML (line " + e.getLineNumber() + ")");
    } catch (SAXException | IOException e) {
      throw new ManifestException("not valid XML");
    } catch (ParserConfigurationException e) {
      throw new IllegalStateException("The JDK's XML parser lacks a security feature", e);
    }
  }

  private static Element child(Element owner, String name) {
    List<Element> found = children(owner, name);
    return found.isEmpty() ? null : found.getFirst();
  }

  private static List<Element> children(Element owner, String name) {
    List<Element> found = new ArrayList<>();
    if (owner != null) {
      for (Node node = owner.getFirstChild(); node != null; node = node.getNextSibling()) {
        if (node instanceof Element element && name.equals(element.getLocalName())) {
          found.add(element);
        }
      }
    }
    return found;
  }

  private static String text(Element owner, String name) {
    Element element = child(owner, name);
    return element == null ? null : ownText(element);
  }

  /** The element's own text, without its descendants'; null when blank. */
  private static String ownText(Element element) {
    StringBuilder text = new StringBuilder();
    for (Node node = element.getFirstChild(); node != null; node = node.getNextSibling()) {
      if (node.getNodeType() == Node.TEXT_NODE || node.getNodeType() == Node.CDATA_SECTION_NODE) {
        text.append(node.getNodeValue());
      }
    }
    String value = text.toString().strip();
    return value.isEmpty() ? null : value;
  }
}
