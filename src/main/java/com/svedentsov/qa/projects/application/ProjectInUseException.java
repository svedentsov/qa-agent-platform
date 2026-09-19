package com.svedentsov.qa.projects.application;

import com.svedentsov.qa.projects.api.ProjectDeletionBlocker;

import java.util.List;

public final class ProjectInUseException extends RuntimeException {

    private final List<ProjectDeletionBlocker> blockers;

    public ProjectInUseException(List<ProjectDeletionBlocker> blockers) {
        super("Проект используется и не может быть удалён");
        this.blockers = List.copyOf(blockers == null ? List.of() : blockers);
    }

    public List<ProjectDeletionBlocker> blockers() {
        return blockers;
    }
}
