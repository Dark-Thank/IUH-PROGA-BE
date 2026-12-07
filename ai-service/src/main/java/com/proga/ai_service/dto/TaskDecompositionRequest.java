package com.proga.ai_service.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import lombok.*;

@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class TaskDecompositionRequest {
    @NotNull(message = "Space ID is required")
    private Long spaceId;

    private Long threadId; // Optional thread ID to maintain session continuity

    @NotBlank(message = "Requirement text is required")
    private String requirementText;

    private String currentTasksJson; // Real-time client-side WBS canvas state (dragged/modified tasks)

    /**
     * Explicitly indicates whether the user is adding/expanding tasks for an EXISTING ongoing space
     * (true) versus designing a brand NEW space through the multi-turn Clarification -> Demo Plan -> WBS flow (false).
     */
    private Boolean existingSpaceMode;
}
