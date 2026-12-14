package com.proga.ai_service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.proga.ai_service.client.WorkspaceClient;
import com.proga.ai_service.dto.TaskDecompositionRequest;
import com.proga.ai_service.dto.TaskDecompositionResponse;
import com.proga.ai_service.model.AiChatMessage;
import com.proga.ai_service.model.AiThread;
import com.proga.ai_service.model.SenderType;
import com.proga.ai_service.repository.AiChatMessageRepository;
import com.proga.ai_service.repository.AiKnowledgeSampleRepository;
import com.proga.ai_service.repository.AiThreadRepository;
import com.proga.ai_service.service.VectorStoreService;
import com.proga.ai_service.service.impl.AiServiceImpl;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.Collections;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

/**
 * Verifies all 5 stages of Requirement Agent decomposition locally in < 2 seconds
 * without external DB or Gemini network calls, catching String.format / stage routing / JSON parsing bugs before push.
 */
class AiServiceStageFlowTest {

    private AiThreadRepository threadRepository;
    private AiChatMessageRepository messageRepository;
    private AiKnowledgeSampleRepository knowledgeSampleRepository;
    private WorkspaceClient workspaceClient;
    private VectorStoreService vectorStoreService;
    private AiServiceImpl aiService;

    @BeforeEach
    void setUp() {
        threadRepository = mock(AiThreadRepository.class);
        messageRepository = mock(AiChatMessageRepository.class);
        knowledgeSampleRepository = mock(AiKnowledgeSampleRepository.class);
        workspaceClient = mock(WorkspaceClient.class);
        vectorStoreService = new VectorStoreService();

        aiService = new AiServiceImpl(
                threadRepository,
                messageRepository,
                workspaceClient,
                new ObjectMapper(),
                vectorStoreService,
                knowledgeSampleRepository
        );

        ReflectionTestUtils.setField(aiService, "geminiApiKey", "");
        ReflectionTestUtils.setField(aiService, "geminiModel", "gemini-3.6-flash");
        ReflectionTestUtils.setField(aiService, "geminiFallbackModel", "gemini-2.5-flash");
        aiService.initRagKnowledgeBase();

        when(knowledgeSampleRepository.findAllByOrderByCreatedAtDesc()).thenReturn(Collections.emptyList());
        when(threadRepository.save(any(AiThread.class))).thenAnswer(inv -> {
            AiThread t = inv.getArgument(0);
            t.setId(100L);
            return t;
        });
        when(threadRepository.findById(100L)).thenReturn(Optional.of(AiThread.builder().id(100L).spaceId(1L).build()));
        when(messageRepository.save(any(AiChatMessage.class))).thenAnswer(inv -> inv.getArgument(0));
    }

    @Test
    void stage1_Clarification_ShouldAskOptionsAndReturnEmptyTasks() {
        when(messageRepository.findByThreadIdOrderByCreatedAtAsc(100L)).thenReturn(Collections.emptyList());

        TaskDecompositionResponse resp = aiService.decomposeRequirements(
                TaskDecompositionRequest.builder()
                        .spaceId(1L)
                        .existingSpaceMode(false)
                        .requirementText("[NẠP TÀI LIỆU KẾ HOẠCH FILE agile.docx (16 chunks)]: Hệ thống quản lý dự án")
                        .build()
        );

        assertNotNull(resp);
        assertTrue(resp.getTasks().isEmpty(), "Stage 1 must return empty tasks array");
        assertTrue(resp.getSummary().contains("Option A"), "Stage 1 must contain interactive Option A/B/C");
    }

    @Test
    void stage2_DemoPlan_ShouldNotAutoSkipToCanvasPreview() {
        when(messageRepository.findByThreadIdOrderByCreatedAtAsc(100L)).thenReturn(List.of(
                AiChatMessage.builder().senderType(SenderType.USER).messageContent("[NẠP TÀI LIỆU] Hệ thống quản lý dự án").build(),
                AiChatMessage.builder().senderType(SenderType.ASSISTANT).messageContent("Chọn Option A/B/C").jsonPayload("[]").build()
        ));

        TaskDecompositionResponse resp = aiService.decomposeRequirements(
                TaskDecompositionRequest.builder()
                        .spaceId(1L)
                        .threadId(100L)
                        .existingSpaceMode(false)
                        .requirementText("1. Option A: Agile/Scrum Sprint 1 tuần\n2. Option A: Nhóm 2 người trong 4 tuần")
                        .build()
        );

        assertNotNull(resp);
        assertTrue(resp.getTasks().isEmpty(), "Stage 2 Demo Plan must return empty tasks (wait for user approval)");
        assertTrue(resp.getSummary().contains("Sprint 1") && resp.getSummary().contains("Sprint 2"),
                "Stage 2 must present multi-Sprint Demo Plan");
    }

    @Test
    void stage2_DemoPlan_EvenWithKeywordDuyetInRequirements_MustNotSkipToCanvas() {
        when(messageRepository.findByThreadIdOrderByCreatedAtAsc(100L)).thenReturn(List.of(
                AiChatMessage.builder().senderType(SenderType.USER).messageContent("[NẠP TÀI LIỆU] Hệ thống quản lý dự án").build(),
                AiChatMessage.builder().senderType(SenderType.ASSISTANT).messageContent("Chọn Option A/B/C").jsonPayload("[]").build()
        ));

        TaskDecompositionResponse resp = aiService.decomposeRequirements(
                TaskDecompositionRequest.builder()
                        .spaceId(1L)
                        .threadId(100L)
                        .existingSpaceMode(false)
                        .requirementText("1. Option A: Scrum 1 tuần, có tính năng duyệt bài và tạo task tự động")
                        .build()
        );

        assertNotNull(resp);
        assertTrue(resp.getTasks().isEmpty(), "Stage 2 must NEVER skip to Canvas before a Demo Plan has been shown");
        assertTrue(resp.getSummary().contains("Sprint 1"), "Stage 2 must still return Demo Plan");
    }

    @Test
    void stage3_ApproveDemoPlan_ShouldNotThrowFormatConversionException() {
        when(messageRepository.findByThreadIdOrderByCreatedAtAsc(100L)).thenReturn(List.of(
                AiChatMessage.builder().senderType(SenderType.USER).messageContent("[NẠP TÀI LIỆU] Hệ thống quản lý dự án").build(),
                AiChatMessage.builder().senderType(SenderType.ASSISTANT).messageContent("Chọn Option A/B/C").jsonPayload("[]").build(),
                AiChatMessage.builder().senderType(SenderType.USER).messageContent("Option A").build(),
                AiChatMessage.builder().senderType(SenderType.ASSISTANT).messageContent("Bản Kế Hoạch Dự Án Sơ Bộ...").jsonPayload("[]").build()
        ));

        TaskDecompositionResponse resp = aiService.decomposeRequirements(
                TaskDecompositionRequest.builder()
                        .spaceId(1L)
                        .threadId(100L)
                        .existingSpaceMode(false)
                        .requirementText("Duyệt và chốt kế hoạch dự án: PROGA\n"
                                + "- Sprint 1 (7 ngày) [Phạm vi: Khởi tạo] -> GỒM ĐÚNG 2 TASK: Task 1.1: Thiết kế CSDL | Task 1.2: Xây dựng Auth JWT\n"
                                + "- Sprint 2 (14 ngày) [Phạm vi: Nghiệp vụ] -> GỒM ĐÚNG 1 TASK: Task 2.1: Xây dựng bảng Kanban")
                        .build()
        );

        assertNotNull(resp);
        assertFalse(resp.getTasks().isEmpty(), "Stage 3 must generate WBS tasks after approval");
        assertTrue(resp.getTasks().stream().allMatch(t -> t.getEstimatedDays() >= 1), "Estimated days must be >= 1");
        assertTrue(resp.getTasks().stream().noneMatch(t -> t.getSprint().contains("ngày)")),
                "Sprint names must NEVER contain '(7 ngày)' or '(14 ngày)'");
    }

    @Test
    void stage4_ModifyCanvas_ShouldSucceedWithoutException() {
        when(messageRepository.findByThreadIdOrderByCreatedAtAsc(100L)).thenReturn(List.of(
                AiChatMessage.builder().senderType(SenderType.USER).messageContent("Hệ thống quản lý dự án").build(),
                AiChatMessage.builder().senderType(SenderType.ASSISTANT).messageContent("Đã phân rã")
                        .jsonPayload("[{\"sprint\":\"Sprint 1\",\"title\":\"Thiết kế CSDL\"}]").build()
        ));

        TaskDecompositionResponse resp = aiService.decomposeRequirements(
                TaskDecompositionRequest.builder()
                        .spaceId(1L)
                        .threadId(100L)
                        .existingSpaceMode(false)
                        .currentTasksJson("[{\"sprint\":\"Sprint 1\",\"title\":\"Thiết kế CSDL\"}]")
                        .requirementText("Thêm 1 task kiểm thử bảo mật vào Sprint 2")
                        .build()
        );

        assertNotNull(resp);
        assertFalse(resp.getTasks().isEmpty());
    }

    @Test
    void existingSpaceMode_ShouldDecomposeTasksDirectly() {
        when(messageRepository.findByThreadIdOrderByCreatedAtAsc(100L)).thenReturn(Collections.emptyList());

        TaskDecompositionResponse resp = aiService.decomposeRequirements(
                TaskDecompositionRequest.builder()
                        .spaceId(5L)
                        .existingSpaceMode(true)
                        .requirementText("Thêm tính năng xuất báo cáo PDF vào Sprint 3")
                        .build()
        );

        assertNotNull(resp);
        assertFalse(resp.getTasks().isEmpty(), "Existing space mode should directly return tasks");
    }
}
