package com.proga.workspace_service.service;

import com.proga.workspace_service.dto.TaskRequest;
import com.proga.workspace_service.dto.TaskResponse;
import com.proga.workspace_service.model.Priority;
import com.proga.workspace_service.model.Task;
import com.proga.workspace_service.model.TaskStatus;
import com.proga.workspace_service.repository.TaskRepository;
import jakarta.annotation.PostConstruct;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
public class TaskServiceImpl implements TaskService {

    private final TaskRepository taskRepository;
    private final com.proga.workspace_service.repository.SprintRepository sprintRepository;
    private final com.proga.workspace_service.repository.WorkspaceLogRepository workspaceLogRepository;
    private final com.proga.workspace_service.repository.SpaceRepository spaceRepository;
    private final SimpMessagingTemplate messagingTemplate;
    private final JdbcTemplate jdbcTemplate;
    private final AppNotificationService appNotificationService;

    private void recordLog(long spaceId, Long taskId, Long userId, String actionType, String oldValue, String newValue, String message) {
        try {
            com.proga.workspace_service.model.Space space = spaceRepository.findById(spaceId).orElse(null);
            long workspaceId = space != null ? space.getWorkspaceId() : 1L;
            workspaceLogRepository.save(com.proga.workspace_service.model.WorkspaceLog.builder()
                    .workspaceId(workspaceId)
                    .taskId(taskId)
                    .userId(userId != null ? userId : 1L)
                    .actionType(actionType)
                    .oldValue(oldValue)
                    .newValue(newValue)
                    .logMessage(message)
                    .build());
        } catch (Exception ignored) {
        }
    }

    @PostConstruct
    public void ensureTaskStatusConstraintUpdated() {
        try {
            jdbcTemplate.execute("ALTER TABLE tasks DROP CONSTRAINT IF EXISTS tasks_status_check");
            jdbcTemplate.execute("UPDATE tasks SET status = 'IN_REVIEW' WHERE status = 'REVIEW'");
        } catch (Exception ignored) {
        }
    }

    private TaskStatus normalizeStatus(TaskStatus status) {
        if (status == null) return TaskStatus.TODO;
        if (status == TaskStatus.REVIEW) return TaskStatus.IN_REVIEW;
        return status;
    }

    @Override
    public TaskResponse createTask(TaskRequest request) {
        Task task = Task.builder()
                .spaceId(request.getSpaceId())
                .sprintId(request.getSprintId())
                .title(request.getTitle())
                .description(request.getDescription())
                .status(normalizeStatus(request.getStatus()))
                .priority(request.getPriority() != null ? request.getPriority() : Priority.MEDIUM)
                .ownerId(request.getOwnerId())
                .startDate(request.getStartDate())
                .dueDate(request.getDueDate())
                .build();

        Task saved = taskRepository.save(task);
        TaskResponse response = mapToResponse(saved);
        recordLog(saved.getSpaceId(), saved.getId(), saved.getOwnerId(), "CREATE_TASK", null, null, "Đã tạo công việc: " + saved.getTitle());
        notifyWebsocket(saved.getSpaceId(), "CREATE", response);
        return response;
    }

    @Override
    public TaskResponse getTaskById(long id) {
        Task task = taskRepository.findByIdAndIsDeletedFalse(id)
                .orElseThrow(() -> new RuntimeException("Task not found with id: " + id));
        return mapToResponse(task);
    }

    @Override
    public List<TaskResponse> getTasksBySpace(long spaceId) {
        return taskRepository.findBySpaceIdAndIsDeletedFalseOrderByIdAsc(spaceId).stream()
                .map(this::mapToResponse)
                .collect(Collectors.toList());
    }

    @Override
    public List<TaskResponse> getTasksBySprint(long sprintId) {
        return taskRepository.findBySprintIdAndIsDeletedFalse(sprintId).stream()
                .map(this::mapToResponse)
                .collect(Collectors.toList());
    }

    @Override
    public List<TaskResponse> getTasksByOwner(long ownerId) {
        return taskRepository.findByOwnerIdAndIsDeletedFalse(ownerId).stream()
                .map(this::mapToResponse)
                .collect(Collectors.toList());
    }

    @Override
    public TaskResponse updateTask(long id, TaskRequest request) {
        Task task = taskRepository.findByIdAndIsDeletedFalse(id)
                .orElseThrow(() -> new RuntimeException("Task not found with id: " + id));

        Long oldOwnerId = task.getOwnerId();
        TaskStatus oldStatus = task.getStatus();
        TaskStatus newStatus = request.getStatus() != null ? normalizeStatus(request.getStatus()) : oldStatus;

        task.setTitle(request.getTitle());
        task.setSprintId(request.getSprintId());
        task.setDescription(request.getDescription());
        if (request.getStatus() != null) task.setStatus(newStatus);
        if (request.getPriority() != null) task.setPriority(request.getPriority());
        if (request.getOwnerId() == null || request.getOwnerId() <= 0) {
            task.setOwnerId(null);
        } else {
            task.setOwnerId(request.getOwnerId());
        }
        task.setStartDate(request.getStartDate());
        task.setDueDate(request.getDueDate());

        Task updated = taskRepository.save(task);
        TaskResponse response = mapToResponse(updated);
        recordLog(updated.getSpaceId(), updated.getId(), updated.getOwnerId(), "UPDATE_TASK", null, null, "Đã cập nhật công việc: " + updated.getTitle());
        notifyWebsocket(updated.getSpaceId(), "UPDATE", response);

        // Gửi thông báo phân công nếu có người phụ trách mới
        if (updated.getOwnerId() != null && !updated.getOwnerId().equals(oldOwnerId)) {
            appNotificationService.sendTaskAssigned(updated, null, null);
        }

        // Gửi thông báo chuyển trạng thái
        if (newStatus == TaskStatus.DONE && oldStatus != TaskStatus.DONE) {
            appNotificationService.sendTaskApproved(updated, null, null);
        } else if ((oldStatus == TaskStatus.IN_REVIEW || oldStatus == TaskStatus.REVIEW) && newStatus == TaskStatus.IN_PROGRESS) {
            appNotificationService.sendTaskRejected(updated, null, null, null);
        } else if (newStatus == TaskStatus.IN_REVIEW && oldStatus != TaskStatus.IN_REVIEW && oldStatus != TaskStatus.REVIEW) {
            appNotificationService.sendTaskSubmittedForReview(updated, updated.getOwnerId(), null);
        }

        return response;
    }

    private String toVietnameseStatus(TaskStatus status) {
        if (status == null) return "Cần làm";
        switch (status) {
            case TODO: return "Cần làm";
            case IN_PROGRESS: return "Đang làm";
            case IN_REVIEW:
            case REVIEW: return "Chờ duyệt";
            case DONE: return "Đã xong";
            default: return status.name();
        }
    }

    @Override
    public TaskResponse updateTaskStatus(long id, TaskStatus status) {
        Task task = taskRepository.findByIdAndIsDeletedFalse(id)
                .orElseThrow(() -> new RuntimeException("Task not found with id: " + id));
        TaskStatus oldStatus = task.getStatus();
        TaskStatus newStatus = normalizeStatus(status);
        task.setStatus(newStatus);
        Task updated = taskRepository.save(task);
        TaskResponse response = mapToResponse(updated);
        String oldVn = toVietnameseStatus(oldStatus);
        String newVn = toVietnameseStatus(updated.getStatus());
        recordLog(updated.getSpaceId(), updated.getId(), updated.getOwnerId(), "STATUS_CHANGE", oldVn, newVn, "Chuyển trạng thái từ '" + oldVn + "' sang '" + newVn + "'");
        notifyWebsocket(updated.getSpaceId(), "UPDATE_STATUS", response);

        // Chỉ thông báo các mốc quan trọng: Duyệt hoàn thành (DONE), Từ chối nghiệm thu, Chờ duyệt (IN_REVIEW).
        // Các chuyển trạng thái nội bộ thông thường (Cần làm <-> Đang làm) đã được ghi nhận trong Nhật ký hoạt động, không gửi spam thông báo/email.
        if (newStatus == TaskStatus.DONE && oldStatus != TaskStatus.DONE) {
            appNotificationService.sendTaskApproved(updated, null, null);
        } else if ((oldStatus == TaskStatus.IN_REVIEW || oldStatus == TaskStatus.REVIEW) && newStatus == TaskStatus.IN_PROGRESS) {
            appNotificationService.sendTaskRejected(updated, null, null, null);
        } else if (newStatus == TaskStatus.IN_REVIEW && oldStatus != TaskStatus.IN_REVIEW && oldStatus != TaskStatus.REVIEW) {
            appNotificationService.sendTaskSubmittedForReview(updated, updated.getOwnerId(), null);
        }

        return response;
    }

    @Override
    public void deleteTask(long id) {
        Task task = taskRepository.findByIdAndIsDeletedFalse(id)
                .orElseThrow(() -> new RuntimeException("Task not found with id: " + id));
        validateTaskDeletion(task);

        task.setDeleted(true);
        task.setDeletedAt(java.time.LocalDateTime.now());
        Task saved = taskRepository.save(task);
        recordLog(saved.getSpaceId(), saved.getId(), saved.getOwnerId(), "DELETE_TASK", null, null, "Đã chuyển công việc vào thùng rác: " + saved.getTitle());

        long spaceId = saved.getSpaceId();
        TaskResponse response = mapToResponse(saved);
        notifyWebsocket(spaceId, "DELETE", response);
    }

    @Override
    @org.springframework.transaction.annotation.Transactional
    public void deleteTasksBatch(List<Long> ids) {
        if (ids == null || ids.isEmpty()) return;
        List<Task> tasks = taskRepository.findAllById(ids).stream()
                .filter(t -> !t.isDeleted())
                .collect(Collectors.toList());

        java.time.LocalDateTime now = java.time.LocalDateTime.now();
        for (Task t : tasks) {
            validateTaskDeletion(t);
            t.setDeleted(true);
            t.setDeletedAt(now);
        }
        taskRepository.saveAll(tasks);

        for (Task t : tasks) {
            notifyWebsocket(t.getSpaceId(), "DELETE", mapToResponse(t));
        }
    }

    @Override
    @org.springframework.transaction.annotation.Transactional
    public void assignTasksBatch(List<com.proga.workspace_service.dto.BatchAssignTaskRequest.AssignItem> assignments) {
        if (assignments == null || assignments.isEmpty()) return;
        Map<Long, com.proga.workspace_service.dto.BatchAssignTaskRequest.AssignItem> map = assignments.stream()
                .filter(a -> a.getTaskId() != null)
                .collect(Collectors.toMap(
                        com.proga.workspace_service.dto.BatchAssignTaskRequest.AssignItem::getTaskId,
                        a -> a,
                        (k1, k2) -> k2
                ));

        List<Task> tasks = taskRepository.findAllById(map.keySet());
        for (Task t : tasks) {
            com.proga.workspace_service.dto.BatchAssignTaskRequest.AssignItem item = map.get(t.getId());
            if (item != null) {
                if (item.getOwnerId() != null) {
                    t.setOwnerId(item.getOwnerId());
                }
                LocalDateTime start = item.getParsedStartDate();
                if (start != null) {
                    t.setStartDate(start);
                }
                LocalDateTime due = item.getParsedDueDate();
                if (due != null) {
                    t.setDueDate(due);
                }
            }
        }
        List<Task> savedTasks = taskRepository.saveAll(tasks);
        for (Task t : savedTasks) {
            notifyWebsocket(t.getSpaceId(), "UPDATE", mapToResponse(t));
        }
    }

    @Override
    public List<TaskResponse> getDeletedTasksBySpace(long spaceId) {
        return taskRepository.findBySpaceIdAndIsDeletedTrueOrderByDeletedAtDesc(spaceId).stream()
                .map(this::mapToResponse)
                .collect(Collectors.toList());
    }

    @Override
    public TaskResponse restoreTask(long id) {
        Task task = taskRepository.findById(id)
                .orElseThrow(() -> new RuntimeException("Task not found with id: " + id));
        if (!task.isDeleted()) {
            return mapToResponse(task);
        }
        task.setDeleted(false);
        task.setDeletedAt(null);
        Task saved = taskRepository.save(task);
        TaskResponse response = mapToResponse(saved);
        recordLog(saved.getSpaceId(), saved.getId(), saved.getOwnerId(), "RESTORE_TASK", null, null, "Đã khôi phục công việc: " + saved.getTitle());
        notifyWebsocket(saved.getSpaceId(), "RESTORE", response);
        return response;
    }

    @Override
    public void permanentDeleteTask(long id) {
        Task task = taskRepository.findById(id)
                .orElseThrow(() -> new RuntimeException("Task not found with id: " + id));
        taskRepository.deleteById(id);
        notifyWebsocket(task.getSpaceId(), "PERMANENT_DELETE", mapToResponse(task));
    }

    @Override
    @org.springframework.transaction.annotation.Transactional
    public void purgeExpiredDeletedTasks() {
        java.time.LocalDateTime threshold = java.time.LocalDateTime.now().minusDays(15);
        List<Task> expiredTasks = taskRepository.findByIsDeletedTrueAndDeletedAtBefore(threshold);
        if (!expiredTasks.isEmpty()) {
            taskRepository.deleteAll(expiredTasks);
            for (Task t : expiredTasks) {
                notifyWebsocket(t.getSpaceId(), "PERMANENT_DELETE", mapToResponse(t));
            }
        }
    }

    private void validateTaskDeletion(Task task) {
        if (task.getSprintId() != null) {
            com.proga.workspace_service.model.Sprint sprint = sprintRepository.findById(task.getSprintId()).orElse(null);
            if (sprint != null) {
                if (sprint.getStatus() == com.proga.workspace_service.model.SprintStatus.CLOSED) {
                    throw new IllegalStateException("Không được phép xóa công việc trong Sprint đã đóng.");
                }
                if (sprint.getStatus() == com.proga.workspace_service.model.SprintStatus.ACTIVE && task.getStatus() != com.proga.workspace_service.model.TaskStatus.TODO) {
                    throw new IllegalStateException("Trong Sprint đang diễn ra, chỉ được phép xóa các công việc ở trạng thái Cần làm (TODO).");
                }
            }
        }
    }

    private void notifyWebsocket(long spaceId, String action, TaskResponse response) {
        try {
            Map<String, Object> payload = Map.of(
                    "action", action,
                    "spaceId", spaceId,
                    "taskId", response.getId(),
                    "task", response
            );
            String destination = "/topic/space/" + spaceId + "/tasks";
            messagingTemplate.convertAndSend(destination, (Object) payload);
        } catch (Exception e) {
            System.err.println("STOMP Websocket notification error: " + e.getMessage());
        }
    }

    private TaskResponse mapToResponse(Task task) {
        return TaskResponse.builder()
                .id(task.getId())
                .spaceId(task.getSpaceId())
                .sprintId(task.getSprintId())
                .title(task.getTitle())
                .description(task.getDescription())
                .status(normalizeStatus(task.getStatus()))
                .priority(task.getPriority())
                .ownerId(task.getOwnerId())
                .startDate(task.getStartDate())
                .dueDate(task.getDueDate())
                .createdAt(task.getCreatedAt())
                .isDeleted(task.isDeleted())
                .deletedAt(task.getDeletedAt())
                .build();
    }
}
