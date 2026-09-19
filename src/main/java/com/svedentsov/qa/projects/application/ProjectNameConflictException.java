package com.svedentsov.qa.projects.application;

public final class ProjectNameConflictException extends RuntimeException {

    public ProjectNameConflictException() {
        super("Проект с таким названием уже существует");
    }
}
