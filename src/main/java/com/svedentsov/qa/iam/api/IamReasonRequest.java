package com.svedentsov.qa.iam.api;

import jakarta.validation.constraints.Size;

public record IamReasonRequest(@Size(max = 500) String reason) {
}
