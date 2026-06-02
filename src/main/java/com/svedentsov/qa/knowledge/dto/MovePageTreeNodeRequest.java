package com.svedentsov.qa.knowledge.dto;

import lombok.Getter;
import lombok.Setter;

import java.util.UUID;

@Getter
@Setter
public class MovePageTreeNodeRequest {
    private UUID parentId;
    private Integer sortOrder;
}
