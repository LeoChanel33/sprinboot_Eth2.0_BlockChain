package com.example.demo.agent;

import com.example.demo.eth20.controller.Admin_APIController;
import com.example.demo.eth20.controller.Client_APIController;
import java.util.Arrays;
import java.util.Set;
import java.util.TreeSet;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Test;
import org.springframework.core.annotation.AnnotatedElementUtils;
import org.springframework.web.bind.annotation.RequestMapping;
import static org.junit.jupiter.api.Assertions.*;

class AgentApiCatalogTests {
    @Test
    void everyClientAndAdminControllerRouteIsRegisteredForItsAudience() {
        assertCoverage(Client_APIController.class, AgentRole.CLIENT);
        assertCoverage(Admin_APIController.class, AgentRole.ADMIN);
    }

    private void assertCoverage(Class<?> controller, AgentRole role) {
        var root = AnnotatedElementUtils.findMergedAnnotation(controller, RequestMapping.class);
        assertNotNull(root);
        String prefix = "/" + root.value()[0].replaceAll("^/+|/+$", "");
        Set<String> declared = new TreeSet<>();
        Arrays.stream(controller.getDeclaredMethods()).forEach(method -> {
            var mapping = AnnotatedElementUtils.findMergedAnnotation(method, RequestMapping.class);
            if (mapping == null) return;
            for (var verb : mapping.method()) {
                for (var path : mapping.value()) declared.add(verb.name() + " " + (prefix + "/" + path).replaceAll("/{2,}", "/"));
            }
        });
        assertFalse(declared.isEmpty());
        var registered = new AgentApiCatalog().operations(role).stream()
                .filter(operation -> operation.path().startsWith(prefix + "/"))
                .map(operation -> operation.httpMethod() + " " + operation.path())
                .collect(Collectors.toCollection(TreeSet::new));
        assertEquals(declared, registered, controller.getSimpleName() + " differs from the Agent API catalog");
    }
}
