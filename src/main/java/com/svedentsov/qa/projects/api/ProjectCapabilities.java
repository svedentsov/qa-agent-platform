package com.svedentsov.qa.projects.api;

/** Actions that the current trusted identity may perform on a project. */
public record ProjectCapabilities(
        boolean view,
        boolean edit,
        boolean archive,
        boolean restore,
        boolean delete
) {
}
