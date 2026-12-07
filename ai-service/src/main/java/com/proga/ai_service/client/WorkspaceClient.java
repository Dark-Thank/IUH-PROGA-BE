package com.proga.ai_service.client;

import com.proga.ai_service.dto.ApiResponse;
import com.proga.ai_service.dto.SpaceDto;
import com.proga.ai_service.dto.TaskDto;
import org.springframework.cloud.openfeign.FeignClient;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;

import java.util.List;

@FeignClient(name = "workspace-service")
public interface WorkspaceClient {

    @GetMapping("/api/v1/spaces/{id}")
    ApiResponse<SpaceDto> getSpaceById(@PathVariable("id") long id);

    @GetMapping("/api/v1/tasks/space/{spaceId}")
    ApiResponse<List<TaskDto>> getTasksBySpace(@PathVariable("spaceId") long spaceId);

    @GetMapping("/api/v1/tasks/{id}")
    ApiResponse<TaskDto> getTaskById(@PathVariable("id") long id);

    @GetMapping("/api/v1/spaces/{spaceId}/notes")
    ApiResponse<List<java.util.Map<String, Object>>> getNotesBySpaceId(@PathVariable("spaceId") long spaceId);

    @GetMapping("/api/v1/spaces/{spaceId}/logs")
    ApiResponse<List<java.util.Map<String, Object>>> getLogsBySpaceId(@PathVariable("spaceId") long spaceId);

    @GetMapping("/api/v1/spaces/{id}/members")
    ApiResponse<List<java.util.Map<String, Object>>> getSpaceMembers(@PathVariable("id") long id);

    @GetMapping("/api/v1/sprints/space/{spaceId}")
    ApiResponse<List<java.util.Map<String, Object>>> getSprintsBySpace(@PathVariable("spaceId") long spaceId);
}
