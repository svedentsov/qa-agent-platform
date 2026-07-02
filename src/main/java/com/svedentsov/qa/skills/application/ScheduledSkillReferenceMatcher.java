package com.svedentsov.qa.skills.application;

import com.svedentsov.qa.schedule.entity.ScheduledJob;
import com.svedentsov.qa.skills.api.dto.SkillDtos.SkillSummaryResponse;
import org.springframework.stereotype.Service;

import java.util.Locale;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import java.util.stream.Stream;

@Service
public class ScheduledSkillReferenceMatcher {

    public boolean references(SkillSummaryResponse skill, ScheduledJob job) {
        if (skill == null || job == null || !job.isEnabled()) {
            return false;
        }
        Set<String> tokens = tokens(skill.id(), skill.slug(), skill.name());
        if (tokens.isEmpty()) {
            return false;
        }
        String searchable = String.join("\n",
                safe(job.getParameters()),
                safe(job.getTargetName()),
                safe(job.getPipelineName()),
                safe(job.getDescription())
        ).toLowerCase(Locale.ROOT);
        return tokens.stream().anyMatch(searchable::contains);
    }

    private Set<String> tokens(UUID id, String slug, String name) {
        return Stream.of(id == null ? "" : id.toString(), slug, name)
                .map(this::safe)
                .map(value -> value.toLowerCase(Locale.ROOT))
                .filter(value -> value.length() >= 3)
                .collect(Collectors.toUnmodifiableSet());
    }

    private String safe(String value) {
        return value == null ? "" : value.trim();
    }
}
