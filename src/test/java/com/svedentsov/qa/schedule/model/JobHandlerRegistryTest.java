package com.svedentsov.qa.schedule.model;

import com.svedentsov.qa.schedule.dto.ParameterSchemaField;
import com.svedentsov.qa.schedule.dto.ScheduledJobHandlerDescriptor;
import com.svedentsov.qa.schedule.entity.ScheduledJob;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class JobHandlerRegistryTest {

    @Test
    void shouldExposeExtendedHandlerMetadataAndGeneratedJsonSchema() {
        JobHandlerRegistry registry = new JobHandlerRegistry(List.of(new MetadataHandler()));

        ScheduledJobHandlerDescriptor descriptor = registry.findByClassName(MetadataHandler.class.getName()).orElseThrow();

        assertEquals("Обработчик метаданных", descriptor.displayName());
        assertEquals(ScheduleTargetType.AGENT, descriptor.targetType());
        assertEquals("test-agent", descriptor.targetName());
        assertEquals(ScheduleMappingLevel.WARN, descriptor.level());
        assertEquals("platform", descriptor.owner());
        assertEquals("metadata_handler_v1", descriptor.schemaId());
        assertEquals(List.of("projectId"), descriptor.requiredInputs());
        assertNotNull(descriptor.jsonSchema());
        assertTrue(descriptor.jsonSchema().contains("\"projectId\""));
        assertTrue(descriptor.jsonSchema().contains("\"required\":[\"projectId\"]"));
    }

    private static class MetadataHandler implements JobHandler, JobHandlerMetadata {

        @Override
        public void execute(ScheduledJob job) {
        }

        @Override
        public String displayName() {
            return "Обработчик метаданных";
        }

        @Override
        public ScheduleTargetType targetType() {
            return ScheduleTargetType.AGENT;
        }

        @Override
        public String targetName() {
            return "test-agent";
        }

        @Override
        public ScheduleMappingLevel level() {
            return ScheduleMappingLevel.WARN;
        }

        @Override
        public String owner() {
            return "platform";
        }

        @Override
        public String schemaId() {
            return "metadata_handler_v1";
        }

        @Override
        public List<ParameterSchemaField> parameterSchema() {
            return List.of(new ParameterSchemaField(
                    "projectId",
                    "string",
                    true,
                    "ID проекта",
                    null,
                    List.of(),
                    null,
                    null
            ));
        }
    }
}
