package com.svedentsov.qa.projects.application;

/** The PATCH was based on an older project updated_at value. */
public final class ProjectVersionConflictException extends RuntimeException {

    public ProjectVersionConflictException() {
        super("Проект уже изменён другим пользователем");
    }
}
