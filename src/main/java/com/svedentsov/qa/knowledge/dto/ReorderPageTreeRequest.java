package com.svedentsov.qa.knowledge.dto;

import lombok.Getter;
import lombok.Setter;

import java.util.List;
import java.util.UUID;

@Getter
@Setter
public class ReorderPageTreeRequest {
    private List<UUID> nodeIds;
}
