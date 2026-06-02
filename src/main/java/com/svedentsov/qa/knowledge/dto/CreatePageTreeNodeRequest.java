package com.svedentsov.qa.knowledge.dto;

import lombok.Getter;
import lombok.Setter;

import java.util.UUID;

@Getter
@Setter
public class CreatePageTreeNodeRequest {
    private UUID spaceId;
    private UUID parentId;
    private String itemType;
    private UUID itemId;
    private String title;
    private Integer sortOrder;
}
