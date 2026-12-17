package com.example.systempractice;

import static org.junit.jupiter.api.Assertions.*;

import java.io.InputStream;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import javax.xml.parsers.DocumentBuilderFactory;
import javafx.fxml.FXML;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.NamedNodeMap;
import org.w3c.dom.Node;
import org.w3c.dom.NodeList;

/**
 * Checks, without needing a display, that every screen is connected to its controller:
 * each fx:id has a field, each handler exists, no @FXML field is left unbound, and every
 * style class used by the screens is defined in styles.css.
 */
class FxmlWiringTest {
    private static final String FXML_NS = "http://javafx.com/fxml";

    private static Document parse(String resource) throws Exception {
        DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
        factory.setNamespaceAware(true);
        try (InputStream in = FxmlWiringTest.class.getResourceAsStream(resource)) {
            assertNotNull(in, resource + " must be on the classpath");
            return factory.newDocumentBuilder().parse(in);
        }
    }

    private static List<Element> elements(Element root) {
        List<Element> result = new ArrayList<>();
        result.add(root);
        NodeList children = root.getChildNodes();
        for (int i = 0; i < children.getLength(); i++) {
            if (children.item(i) instanceof Element child) result.addAll(elements(child));
        }
        return result;
    }

    private static Field findField(Class<?> type, String name) {
        for (Class<?> c = type; c != null; c = c.getSuperclass()) {
            try { return c.getDeclaredField(name); } catch (NoSuchFieldException ignored) { }
        }
        return null;
    }

    private static boolean hasHandler(Class<?> type, String name) {
        for (Class<?> c = type; c != null; c = c.getSuperclass()) {
            for (Method m : c.getDeclaredMethods()) {
                if (m.getName().equals(name) && m.getParameterCount() <= 1
                        && (m.isAnnotationPresent(FXML.class) || java.lang.reflect.Modifier.isPublic(m.getModifiers()))) return true;
            }
        }
        return false;
    }

    @ParameterizedTest
    @ValueSource(strings = {"login_page.fxml", "tenant.fxml", "manager.fxml"})
    void everyFxmlIdAndHandlerHasAControllerMember(String fxml) throws Exception {
        Element root = parse(fxml).getDocumentElement();
        String controllerName = root.getAttributeNS(FXML_NS, "controller");
        assertFalse(controllerName.isEmpty(), fxml + " must declare fx:controller");
        Class<?> controller = Class.forName(controllerName);

        Set<String> ids = new HashSet<>();
        for (Element element : elements(root)) {
            String id = element.getAttributeNS(FXML_NS, "id");
            if (!id.isEmpty()) {
                ids.add(id);
                Field field = findField(controller, id);
                assertNotNull(field, fxml + ": no controller field for fx:id=" + id);
                assertTrue(field.isAnnotationPresent(FXML.class), fxml + ": field " + id + " needs @FXML");
                assertEquals(element.getLocalName(), field.getType().getSimpleName(),
                        fxml + ": field " + id + " has the wrong type for <" + element.getLocalName() + ">");
            }
            NamedNodeMap attributes = element.getAttributes();
            for (int i = 0; i < attributes.getLength(); i++) {
                Node attribute = attributes.item(i);
                String value = attribute.getNodeValue();
                if (attribute.getNodeName().startsWith("on") && value.startsWith("#")) {
                    assertTrue(hasHandler(controller, value.substring(1)),
                            fxml + ": no handler method for " + attribute.getNodeName() + "=" + value);
                }
            }
        }

        for (Field field : controller.getDeclaredFields()) {
            if (field.isAnnotationPresent(FXML.class)) {
                assertTrue(ids.contains(field.getName()), fxml + ": @FXML field " + field.getName() + " has no matching fx:id and would stay null");
            }
        }
    }

    @ParameterizedTest
    @ValueSource(strings = {"login_page.fxml", "tenant.fxml", "manager.fxml"})
    void everyStyleClassUsedInFxmlIsDefinedInTheStylesheet(String fxml) throws Exception {
        String css;
        try (InputStream in = FxmlWiringTest.class.getResourceAsStream("styles.css")) {
            assertNotNull(in);
            css = new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
        Set<String> defined = new HashSet<>();
        Matcher m = Pattern.compile("\\.([A-Za-z][A-Za-z0-9_-]*)").matcher(css);
        while (m.find()) defined.add(m.group(1));

        for (Element element : elements(parse(fxml).getDocumentElement())) {
            String classes = element.getAttribute("styleClass");
            if (classes.isBlank()) continue;
            for (String name : classes.trim().split("[\\s,]+")) {
                assertTrue(defined.contains(name), fxml + ": style class '" + name + "' is not defined in styles.css");
            }
        }
    }

    @Test
    void screensAndStylesheetAreOnTheClasspath() {
        assertNotNull(Ui.class.getResource("login_page.fxml"));
        assertNotNull(Ui.class.getResource("tenant.fxml"));
        assertNotNull(Ui.class.getResource("manager.fxml"));
        assertNotNull(Ui.class.getResource("styles.css"));
    }
}
