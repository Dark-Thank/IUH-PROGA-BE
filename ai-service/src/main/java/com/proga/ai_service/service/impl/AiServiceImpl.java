package com.proga.ai_service.service.impl;

import com.proga.ai_service.dto.SynthesizedReportResponse;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.proga.ai_service.client.WorkspaceClient;
import com.proga.ai_service.dto.*;
import com.proga.ai_service.exception.ResourceNotFoundException;
import com.proga.ai_service.model.AgentType;
import com.proga.ai_service.model.AiChatMessage;
import com.proga.ai_service.model.AiThread;
import com.proga.ai_service.model.SenderType;
import com.proga.ai_service.repository.AiChatMessageRepository;
import com.proga.ai_service.repository.AiThreadRepository;
import com.proga.ai_service.service.AiService;
import com.proga.ai_service.service.VectorStoreService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.chat.messages.SystemMessage;
import org.springframework.ai.chat.messages.UserMessage;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.*;
import com.proga.ai_service.model.AiKnowledgeSample;
import com.proga.ai_service.repository.AiKnowledgeSampleRepository;
import java.util.stream.Collectors;

@Slf4j
@Service
@RequiredArgsConstructor
public class AiServiceImpl implements AiService {

    private final AiThreadRepository threadRepository;
    private final AiChatMessageRepository messageRepository;
    private final WorkspaceClient workspaceClient;
    private final ObjectMapper objectMapper;
    private final VectorStoreService vectorStoreService;
    private final AiKnowledgeSampleRepository knowledgeSampleRepository;

    @Autowired(required = false)
    private ChatModel chatModel;

    @Value("${gemini.api-key:}")
    private String geminiApiKey;

    @Value("${gemini.model:gemini-3.6-flash}")
    private String geminiModel;

    @Value("${gemini.fallback-model:gemini-2.5-flash}")
    private String geminiFallbackModel;

    private final HttpClient geminiHttpClient = HttpClient.newBuilder()
            .version(HttpClient.Version.HTTP_1_1)
            .connectTimeout(Duration.ofSeconds(8))
            .build();

    private static final String AI_STUDIO_ENDPOINT = "https://generativelanguage.googleapis.com/v1beta/models/%s:generateContent";
    private static final String VERTEX_EXPRESS_ENDPOINT = "https://aiplatform.googleapis.com/v1/publishers/google/models/%s:generateContent";

    private volatile String cachedEndpointTemplate = null;
    private volatile String cachedModelName = null;
    private volatile String lastGeminiDiagnostic = "Chưa gọi AI lần nào";

    @Override
    @Transactional
    public AiThreadResponse getOrCreateThread(long spaceId, AgentType agentType) {
        AiThread thread = threadRepository.findBySpaceIdAndAgentType(spaceId, agentType)
                .orElseGet(() -> threadRepository.save(
                        AiThread.builder()
                                .spaceId(spaceId)
                                .agentType(agentType)
                                .openaiThreadId("thread_" + UUID.randomUUID().toString())
                                .build()));
        return mapToThreadResponse(thread);
    }

    @Override
    @Transactional(readOnly = true)
    public List<AiThreadResponse> getThreadsBySpace(long spaceId) {
        return threadRepository.findBySpaceId(spaceId).stream()
                .map(this::mapToThreadResponse)
                .collect(Collectors.toList());
    }

    @Override
    @Transactional(readOnly = true)
    public List<AiChatMessageResponse> getThreadMessages(long threadId) {
        if (!threadRepository.existsById(threadId)) {
            throw new ResourceNotFoundException("AiThread not found with id: " + threadId);
        }
        return messageRepository.findByThreadIdOrderByCreatedAtAsc(threadId).stream()
                .map(this::mapToMessageResponse)
                .collect(Collectors.toList());
    }

    @Override
    @Transactional
    public AiChatMessageResponse chat(ChatRequest request) {
        AiThreadResponse thread = getOrCreateThread(request.getSpaceId(), request.getAgentType());

        // Save User Message
        AiChatMessage userMsg = messageRepository.save(AiChatMessage.builder()
                .threadId(thread.getId())
                .senderType(SenderType.USER)
                .messageContent(request.getPrompt())
                .build());

        // Construct System Context based on Agent Type
        String systemPromptStr = buildSystemPrompt(request.getAgentType());
        String fullUserPrompt = request.getPrompt();

        // Optional task context
        if (request.getTaskId() != null) {
            try {
                ApiResponse<TaskDto> taskResp = workspaceClient.getTaskById(request.getTaskId());
                if (taskResp != null && taskResp.getData() != null) {
                    TaskDto t = taskResp.getData();
                    fullUserPrompt += String.format(
                            "\n\n[Context Task details: Title='%s', Status='%s', Priority='%s', Desc='%s']",
                            t.getTitle(), t.getStatus(), t.getPriority(), t.getDescription());
                }
            } catch (Exception e) {
                log.warn("Failed to fetch task context via Feign client: {}", e.getMessage());
            }
        }

        String assistantReply = callAiModel(systemPromptStr, fullUserPrompt);

        // Save Assistant Message
        AiChatMessage assistantMsg = messageRepository.save(AiChatMessage.builder()
                .threadId(thread.getId())
                .senderType(SenderType.ASSISTANT)
                .messageContent(assistantReply)
                .build());

        return mapToMessageResponse(assistantMsg);
    }

    private List<Map<String, Object>> ragSamples = new ArrayList<>();

    @jakarta.annotation.PostConstruct
    public void initRagKnowledgeBase() {
        try (InputStream is = getClass().getResourceAsStream("/rag/task_decomposition_samples.json")) {
            if (is != null) {
                String json = new String(is.readAllBytes(), StandardCharsets.UTF_8);
                ragSamples = objectMapper.readValue(json, new TypeReference<List<Map<String, Object>>>() {
                });
                log.info("Successfully loaded {} RAG Task Decomposition sample datasets into AI-Service memory.",
                        ragSamples.size());
            } else {
                log.warn("RAG sample dataset file /rag/task_decomposition_samples.json not found.");
            }
        } catch (Exception e) {
            log.error("Failed to load RAG sample dataset: {}", e.getMessage(), e);
        }
    }

    private Map<String, Object> findBestMatchingRagSample(String userRequirement) {
        if (userRequirement == null || userRequirement.isBlank())
            return null;

        String reqLower = userRequirement.toLowerCase();
        Map<String, Object> bestSample = null;
        int maxScore = 0;

        // 1. Dynamic Knowledge Search from previously harvested Spaces
        try {
            List<AiKnowledgeSample> harvestedList = knowledgeSampleRepository.findAllByOrderByCreatedAtDesc();
            for (AiKnowledgeSample hs : harvestedList) {
                String domain = hs.getDomain() != null ? hs.getDomain() : "";
                String title = hs.getTitle() != null ? hs.getTitle() : "";
                String reqText = hs.getRequirementText() != null ? hs.getRequirementText() : "";
                String combinedText = (domain + " " + title + " " + reqText).toLowerCase();

                int score = 0;
                String[] keywords = reqLower.split("\\s+");
                for (String kw : keywords) {
                    if (kw.length() > 2 && combinedText.contains(kw)) {
                        score += 2; // Extra weight for matching user-harvested spaces
                    }
                }

                if (score > maxScore && score >= 2) {
                    maxScore = score;
                    Map<String, Object> map = new HashMap<>();
                    map.put("id", "harvested-" + hs.getId());
                    map.put("domain", hs.getDomain());
                    map.put("title", hs.getTitle());
                    map.put("requirementText", hs.getRequirementText());
                    map.put("summary", hs.getSummary());
                    map.put("isHarvestedSpace", true);
                    map.put("evidenceBenchmark", "Tri Thức Tự Học Từ Dự Án Thực Tế Đã Triển Khai: " + hs.getTitle());
                    try {
                        if (hs.getTasksJson() != null && !hs.getTasksJson().isBlank()) {
                            List<Map<String, Object>> parsedTasks = objectMapper.readValue(
                                    hs.getTasksJson(),
                                    new TypeReference<List<Map<String, Object>>>() {
                                    });
                            map.put("tasks", parsedTasks);
                        }
                    } catch (Exception e) {
                        log.warn("Could not parse tasksJson of harvested space: {}", e.getMessage());
                    }
                    bestSample = map;
                }
            }
        } catch (Exception e) {
            log.warn("Could not query dynamic knowledge samples: {}", e.getMessage());
        }

        // 2. Static RAG Benchmark Dataset Search
        for (Map<String, Object> sample : ragSamples) {
            String domain = (String) sample.getOrDefault("domain", "");
            String title = (String) sample.getOrDefault("title", "");
            String reqText = (String) sample.getOrDefault("requirementText", "");
            String combinedText = (domain + " " + title + " " + reqText).toLowerCase();

            int score = 0;
            String[] keywords = reqLower.split("\\s+");
            for (String kw : keywords) {
                if (kw.length() > 2 && combinedText.contains(kw)) {
                    score += 1;
                }
            }

            if (score > maxScore) {
                maxScore = score;
                bestSample = sample;
            }
        }

        if (bestSample != null) {
            log.info(
                    "RAG Similarity Search selected sample: '{}' (Score: {}, isHarvestedSpace: {}) for requirement: '{}'",
                    bestSample.get("title"), maxScore, bestSample.get("isHarvestedSpace"), userRequirement);
        } else {
            log.info(
                    "RAG Similarity Search found no direct sample match for: '{}'. Proceeding with AI prompt engineering.",
                    userRequirement);
        }
        return bestSample;
    }

    private List<String> extractAllCitationUrls(Map<String, Object> matchedRagSample) {
        Set<String> urls = new LinkedHashSet<>();
        if (matchedRagSample != null) {
            if (matchedRagSample.get("projectManagementUrl") != null) {
                urls.add((String) matchedRagSample.get("projectManagementUrl"));
            }
            if (matchedRagSample.get("legalTechnicalUrl") != null) {
                urls.add((String) matchedRagSample.get("legalTechnicalUrl"));
            }
            if (matchedRagSample.get("empiricalProjectMilestoneUrl") != null) {
                urls.add((String) matchedRagSample.get("empiricalProjectMilestoneUrl"));
            }
            if (matchedRagSample.get("sourceUrl") != null) {
                urls.add((String) matchedRagSample.get("sourceUrl"));
            }
        }
        // Always include baseline Scrum Guide & Agile Standards
        urls.add("https://scrumguides.org/scrum-guide.html");
        urls.add("https://www.agilealliance.org/agile101/");

        return new ArrayList<>(urls);
    }

    @Override
    @Transactional
    public TaskDecompositionResponse decomposeRequirements(TaskDecompositionRequest request) {
        AiThread thread;
        if (request.getThreadId() != null && request.getThreadId() > 0) {
            thread = threadRepository.findById(request.getThreadId())
                    .orElseGet(() -> threadRepository.save(
                            AiThread.builder()
                                    .spaceId(request.getSpaceId())
                                    .agentType(AgentType.REQUIREMENT)
                                    .openaiThreadId("thread_" + UUID.randomUUID().toString())
                                    .build()));
        } else {
            // Always create a BRAND NEW thread when starting a new conversation session
            thread = threadRepository.save(
                    AiThread.builder()
                            .spaceId(request.getSpaceId())
                            .agentType(AgentType.REQUIREMENT)
                            .openaiThreadId("thread_" + UUID.randomUUID().toString())
                            .build());
        }

        // Fetch existing message history in this specific thread BEFORE saving current
        // prompt
        List<AiChatMessage> existingMsgs = messageRepository.findByThreadIdOrderByCreatedAtAsc(thread.getId());

        // Check if thread already has decomposed tasks in previous assistant message or
        // user-provided live WBS canvas
        // (Preview Canvas State)
        String lastAssistantTaskJson = "";
        if (request.getCurrentTasksJson() != null && !request.getCurrentTasksJson().trim().isEmpty()
                && request.getCurrentTasksJson().trim().startsWith("[")) {
            // PRIORITY 1: User explicitly provided the live drag-and-drop / edited WBS
            // canvas state!
            lastAssistantTaskJson = request.getCurrentTasksJson().trim();
        } else {
            // Fallback to database history
            for (int i = existingMsgs.size() - 1; i >= 0; i--) {
                AiChatMessage m = existingMsgs.get(i);
                if (m.getSenderType() == SenderType.ASSISTANT && m.getJsonPayload() != null
                        && m.getJsonPayload().trim().startsWith("[")) {
                    if (!m.getJsonPayload().trim().equals("[]")) {
                        lastAssistantTaskJson = m.getJsonPayload().trim();
                        break;
                    }
                }
            }
        }
        boolean hasExistingDecomposedTasks = !lastAssistantTaskJson.isEmpty();

        long userTurnCount = existingMsgs.stream().filter(m -> m.getSenderType() == SenderType.USER).count() + 1;
        String reqTextLower = request.getRequirementText().toLowerCase();
        boolean isDocumentUpload = reqTextLower.contains("[nạp tài liệu")
                || reqTextLower.contains("tài liệu kế hoạch file")
                || reqTextLower.contains("đính kèm tài liệu")
                || reqTextLower.contains("báo cáo đồ án")
                || reqTextLower.contains("khóa luận tốt nghiệp");

        boolean isExplicitFinalize = !isDocumentUpload && (
                reqTextLower.contains("chốt task") || reqTextLower.contains("tạo task")
                || reqTextLower.contains("phân rã ngay") || reqTextLower.contains("bóc tách ngay")
                || reqTextLower.contains("khởi tạo ngay") || reqTextLower.contains("chốt kế hoạch")
                || reqTextLower.contains("duyệt kế hoạch") || reqTextLower.contains("thống nhất")
                || reqTextLower.contains("ok kế hoạch") || reqTextLower.contains("duyệt")
                || reqTextLower.contains("chốt"));

        // Save User Prompt into Thread
        messageRepository.save(AiChatMessage.builder()
                .threadId(thread.getId())
                .senderType(SenderType.USER)
                .messageContent(request.getRequirementText())
                .build());

        // Perform RAG Similarity Retrieval
        Map<String, Object> matchedRagSample = findBestMatchingRagSample(request.getRequirementText());
        List<String> allCitationUrls = extractAllCitationUrls(matchedRagSample);
        boolean isHarvestedSpace = matchedRagSample != null
                && Boolean.TRUE.equals(matchedRagSample.get("isHarvestedSpace"));
        String harvestedSpaceTitle = isHarvestedSpace
                ? (String) matchedRagSample.getOrDefault("title", "Dự án tương đồng trước")
                : "";

        String sampleJsonContext = "";
        if (matchedRagSample != null) {
            try {
                sampleJsonContext = objectMapper.writeValueAsString(matchedRagSample);
            } catch (Exception ignored) {
            }
        }

        // Extract source references from RAG sample
        String ragSourceRef = matchedRagSample != null
                ? (String) matchedRagSample.getOrDefault("evidenceBenchmark",
                        (String) matchedRagSample.getOrDefault("sourceReference", "PMBOK 7th Edition & IEEE Std 12207"))
                : "PMBOK 7th Edition & Scrum Guide Standards";
        String ragSourceUrl = allCitationUrls.isEmpty() ? "https://scrumguides.org/scrum-guide.html"
                : allCitationUrls.get(0);

        // Explicit Stage Detection: NEVER infer existingSpaceMode purely from spaceId > 0
        // because NEW_SPACE mode also supplies a fallback spaceId to anchor the thread!
        boolean isExistingSpaceDecompose = Boolean.TRUE.equals(request.getExistingSpaceMode())
                || request.getRequirementText().contains("[NGỮ CẢNH DỰ ÁN ĐANG DIỄN RA:")
                || request.getRequirementText().contains("[BÁO CÁO PHÂN TÍCH HIỆN TRẠNG DỰ ÁN DÀNH CHO AI AGENT]");

        boolean isClarificationStage = !isExistingSpaceDecompose && !hasExistingDecomposedTasks && (userTurnCount == 1 || isDocumentUpload);
        boolean isDemoPlanStage = !isExistingSpaceDecompose && !hasExistingDecomposedTasks && !isClarificationStage && !isExplicitFinalize;
        boolean isTaskModificationStage = hasExistingDecomposedTasks;

        // Only query PgVector on Stage 3 (Full WBS generation) to keep Turn 1 & Turn 2 ultra-fast
        if (!isClarificationStage && !isDemoPlanStage && !isTaskModificationStage) {
            List<org.springframework.ai.document.Document> vectorDocs = vectorStoreService
                    .searchSimilarDocuments(request.getRequirementText(), 2);
            if (!vectorDocs.isEmpty()) {
                StringBuilder vContext = new StringBuilder("\n=== NỘI DUNG TÀI LIỆU LIÊN QUAN ===\n");
                for (org.springframework.ai.document.Document doc : vectorDocs) {
                    String chunk = doc.getText();
                    if (chunk != null && chunk.length() > 800) chunk = chunk.substring(0, 800);
                    vContext.append("- ").append(chunk).append("\n");
                }
                sampleJsonContext += vContext.toString();
            }
        }
        // Cap RAG context size so prompt stays fast and lean
        if (sampleJsonContext.length() > 2600) {
            sampleJsonContext = sampleJsonContext.substring(0, 2600) + "...";
        }

        // Build Lean Conversation Memory History (avoid duplicating first message & trim bloat)
        StringBuilder historyBuilder = new StringBuilder();
        historyBuilder.append("=== YÊU CẦU CỐT LÕI BAN ĐẦU ===\n");
        String coreReq = !existingMsgs.isEmpty()
                ? existingMsgs.get(0).getMessageContent()
                : request.getRequirementText();
        if (coreReq != null && coreReq.length() > 5000) {
            coreReq = coreReq.substring(0, 5000) + "...";
        }
        historyBuilder.append(coreReq).append("\n\n");

        if (existingMsgs.size() > 1) {
            historyBuilder.append("=== LỊCH SỬ ĐÀM THOẠI GẦN ĐÂY ===\n");
            int startIdx = Math.max(1, existingMsgs.size() - 6);
            for (int i = startIdx; i < existingMsgs.size(); i++) {
                AiChatMessage msg = existingMsgs.get(i);
                String msgText = msg.getMessageContent();
                if (msgText != null && msgText.length() > 1800) {
                    msgText = msgText.substring(0, 1800) + "...";
                }
                historyBuilder.append(msg.getSenderType() == SenderType.USER ? "Người Dùng: " : "AI Agent: ");
                historyBuilder.append(msgText).append("\n");
            }
        }
        if (!existingMsgs.isEmpty()) {
            historyBuilder.append("Người Dùng (Mới nhất): ").append(request.getRequirementText()).append("\n");
        }

        String systemPrompt;
        if (isTaskModificationStage) {
            // STAGE 4: Direct Task Modification on Decomposed Tasks (PREVIEW CANVAS)
            systemPrompt = String.format(
                    """
                            Bạn là một Requirement Agent (Product Owner / Business Analyst Co-Pilot) chuyên nghiệp cho hệ thống PROGA.
                            CẢNH BÁO TỐI CAO: NGƯỜI DÙNG ĐANG XEM BẢNG TASK PREVIEW ĐÃ PHÂN RÃ TRÊN MÀN HÌNH (CHƯA NẠP VÀO SPACE DB).

                            Danh sách Task Preview hiện tại:
                            %s

                            Yêu cầu điều chỉnh/bổ sung mới nhất của người dùng:
                            "%s"

                            Nhiệm vụ của bạn:
                            1. CHỈ THỰC HIỆN ĐIỀU CHỈNH TRỰC TIẾP TRÊN DANH SÁCH TASK PREVIEW HIỆN TẠI THEO ĐÚNG YÊU CẦU CỦA NGƯỜI DÙNG:
                               - Thêm task mới nếu người dùng yêu cầu thêm.
                               - Sửa đổi thông tin task (tên, mô tả, sprint, vai trò, người phụ trách, độ ưu tiên, rủi ro) nếu yêu cầu sửa.
                               - Xóa task nếu yêu cầu xóa.
                               - Đổi Sprint hoặc chuyển vị trí task theo đúng ý người dùng.
                               - CẢNH BÁO QUAN TRỌNG: Người dùng có thể đã kéo thả / di chuyển các task sang Sprint khác trong "Danh sách Task Preview hiện tại" ở trên. Bạn BẮT BUỘC giữ nguyên trường `sprint` hiện tại của từng task trong danh sách trên! TUYỆT ĐỐI KHÔNG chuyển task về Sprint cũ trừ khi người dùng có yêu cầu rõ ràng.
                            2. TUYỆT ĐỐI KHÔNG TỰ Ý PHÂN RÃ LẠI HOẶC TẠO MỚI TOÀN BỘ CÁC TASK TỪ ĐẦU! Tất cả các task không bị người dùng yêu cầu sửa phải giữ nguyên bản cả về nội dung và Sprint.
                            3. Trả về `isDataSufficient`: true và danh sách `tasks` đã được điều chỉnh.
                            4. Trình bày tóm tắt ngắn gọn thay đổi trong trường `summary`.

                            YÊU CẦU ĐỊNH DẠNG STRICT JSON:
                            {
                              "isDataSufficient": true,
                              "suggestedSpaceName": "Tên dự án gợi ý",
                              "summary": "Tóm tắt ngắn gọn các điểm đã sửa đổi/bổ sung trên Bảng Task Preview theo yêu cầu của bạn",
                              "sourceReference": "%s",
                              "sourceUrl": "%s",
                              "tasks": [
                                {
                                  "sprint": "Tên Sprint",
                                  "title": "Tên task",
                                  "description": "Mô tả công việc",
                                  "priority": "HIGH / MEDIUM / LOW / URGENT",
                                  "estimatedDays": 3,
                                  "bufferDays": 1,
                                  "assignedRole": "Vai trò",
                                  "suggestedMemberName": "Tên người làm",
                                  "riskWarning": "Cảnh báo rủi ro (nếu có)"
                                }
                              ]
                            }
                            """,
                    lastAssistantTaskJson, request.getRequirementText(), ragSourceRef, ragSourceUrl);

        } else if (isExistingSpaceDecompose) {
            // STAGE: DECOMPOSE TASKS DIRECTLY FOR AN ONGOING EXISTING SPACE
            systemPrompt = String.format(
                    """
                            Bạn là Requirement Agent (Business Analyst / Product Owner) chuyên nghiệp của hệ thống PROGA.
                            BẠN ĐANG LÀM VIỆC TRONG MỘT DỰ ÁN (SPACE) CỤ THỂ ĐANG DIỄN RA.
                            TUYỆT ĐỐI KHÔNG HỎI CÁC CÂU HỎI KHẢO SÁT BAN ĐẦU (phương pháp Scrum/Waterfall, chi phí, số lượng thành viên) vì dự án đã được khởi tạo và đang vận hành!

                            Ngữ cảnh dự án hiện tại và các yêu cầu ràng buộc:
                            %s

                            Yêu cầu bóc tách mới nhất của người dùng:
                            "%s"

                            Nhiệm vụ của bạn:
                            1. TẬP TRUNG TỐI ĐA bóc tách các Task nghiệp vụ cụ thể đáp ứng yêu cầu của người dùng cho dự án này.
                            2. Mỗi Task phải là một đầu việc chi tiết, thực tế, làm trong 1 - 3 ngày.
                            3. Gán đúng Sprint theo yêu cầu người dùng hoặc theo ngữ cảnh các Sprint hiện có trong dự án:
                               - Nếu người dùng yêu cầu thêm vào Sprint cụ thể (ví dụ: "Sprint 3" hoặc "Sprint 7"), BẮT BUỘC gán tên Sprint đó.
                               - Nếu người dùng yêu cầu tạo Sprint mới, đặt tên Sprint nối tiếp bắt đầu từ Sprint tiếp theo.
                            4. Đánh số thứ tự Task nối tiếp các Task hiện có trong Space, không tạo lại các tính năng đã hoàn thành.
                            5. Gán vai trò (assignedRole), độ ưu tiên (priority: LOW, MEDIUM, HIGH, URGENT), estimatedDays (1-3 ngày), bufferDays (0-1 ngày), và riskWarning nếu có.
                            6. Trả về isDataSufficient: true và danh sách tasks cụ thể để nạp trực tiếp vào Space.
                            7. Trong trường summary: Trình bày tóm tắt ngắn gọn, chuyên nghiệp về các công việc mới được phân rã cho dự án.

                            YÊU CẦU ĐỊNH DẠNG STRICT JSON:
                            {
                              "isDataSufficient": true,
                              "suggestedSpaceName": "Tên dự án hiện tại",
                              "summary": "Tóm tắt ngắn gọn các công việc mới phân rã cho dự án đang diễn ra",
                              "sourceReference": "%s",
                              "sourceUrl": "%s",
                              "tasks": [
                                {
                                  "sprint": "Tên Sprint",
                                  "title": "Tên task",
                                  "description": "Mô tả chi tiết hạng mục công việc cần làm",
                                  "priority": "HIGH",
                                  "estimatedDays": 2,
                                  "bufferDays": 1,
                                  "assignedRole": "Backend Developer",
                                  "suggestedMemberName": "",
                                  "riskWarning": "Cảnh báo rủi ro (nếu có)"
                                }
                              ]
                            }
                            """,
                    historyBuilder.toString(), request.getRequirementText(), ragSourceRef, ragSourceUrl);

        } else if (isClarificationStage) {
            // STAGE 1 (TURN 1): Mandatory Clarification Interview with Sample Answers
            String learnedSpaceNotice = isHarvestedSpace
                    ? String.format(
                            " Đồng thời bổ sung một lời thông báo chuyên nghiệp: '💡 [TRI THỨC TỔ CHỨC]: Hệ thống nhận diện đề tài của bạn có nhiều nét tương đồng với dự án \"%s\" đã triển khai thành công trước đó. AI sẽ kế thừa các module nền tảng chuẩn và cùng bạn làm rõ các chức năng đặc thù mới.'",
                            harvestedSpaceTitle)
                    : "";

            systemPrompt = String.format(
                    """
                            Bạn là một Requirement Agent (Product Owner / Business Analyst Co-Pilot) chuyên nghiệp cho hệ thống PROGA.
                            ĐÂY LÀ LƯỢT ĐÀM THOẠI LẦN THỨ 1 (Giai đoạn Phỏng vấn & Khảo sát Quản lý Dự án ban đầu).
                            CẢNH BÁO TỐI CAO: DÙ NGƯỜI DÙNG ĐÃ GỬI MÔ TẢ DÀI HOẶC NẠP TÀI LIỆU KẾ HOẠCH/SRS/BRD, BẠN BẮT BUỘC PHẢI HỎI VÀ ĐƯA RA CÁC OPTION LỰA CHỌN ĐỂ LÀM RÕ CÁC YẾU TỐ QUẢN LÝ DỰ ÁN NẾU CHƯA CÓ HOẶC CHƯA ĐẦY ĐỦ!

                            Nhiệm vụ của bạn:
                            1. Đọc yêu cầu bài toán / tài liệu nạp vào. Chào người dùng ngắn gọn và xác nhận đã tiếp nhận tài liệu đề tài.%s
                            2. KIỂM TRA KỸ TÀI LIỆU VỀ 4 KHÍA CẠNH QUẢN LÝ DỰ ÁN SAU ĐÂY:
                               - Khía cạnh 1: Phương pháp / Mô hình Quản lý Dự án (Agile/Scrum, Kanban, Waterfall, Hybrid...)
                               - Khía cạnh 2: Thời gian & Tiến độ thực hiện (Dự kiến bao nhiêu tuần/tháng, bao nhiêu Sprint, thời lượng mỗi Sprint là 1 tuần hay 2 tuần)
                               - Khía cạnh 3: Số lượng thành viên tham gia & Phân bổ vai trò (Quy mô team bao nhiêu người, vai trò nòng cốt Frontend / Backend / Tester / DevOps / Fullstack)
                               - Khía cạnh 4: Chi phí / Ngân sách & Tài nguyên kỹ thuật (Mức ngân sách: Tiết kiệm tối ưu Open-Source / Cloud Free-tier, hay Tiêu chuẩn có Cloud Server trả phí / Enterprise)
                            3. NẾU BẤT KỲ KHÍA CẠNH NÀO Ở TRÊN CHƯA ĐƯỢC NÊU RÕ TRONG TÀI LIỆU: BẮT BUỘC đặt câu hỏi phỏng vấn tương ứng (từ 2 đến 4 câu hỏi trọng tâm).
                            4. QUY TẮC BẮT BUỘC ĐƯA RA CÁC OPTION TRẢ LỜI MẪU CHO MỖI CÂU HỎI:
                               - Mỗi câu hỏi BẮT BUỘC phải đi kèm từ 2 đến 3 lựa chọn (Option A, Option B, Option C) thiết thực, khả thi và bám sát ngữ cảnh đề tài.
                               - Trình bày rõ ràng theo định dạng từng dòng để giao diện người dùng tự động sinh nút bấm click chọn:
                                 1. [Câu hỏi về Phương pháp quản lý & Mô hình dự án]
                                 • Option A: [Mô tả chi tiết lựa chọn A, ví dụ: Agile/Scrum Sprint 1 tuần - bàn giao liên tục và linh hoạt]
                                 • Option B: [Mô tả chi tiết lựa chọn B, ví dụ: Agile/Scrum Sprint 2 tuần - phù hợp module nghiên cứu sâu]
                                 • Option C: [Mô tả chi tiết lựa chọn C, ví dụ: Kanban theo luồng công việc ưu tiên]

                                 2. [Câu hỏi về Thời gian thực hiện & Số lượng thành viên]
                                 • Option A: [Mô tả chi tiết lựa chọn A, ví dụ: Nhóm 2 người (1 Backend/DevOps + 1 Frontend/AI), triển khai trong 6 tuần]
                                 • Option B: [Mô tả chi tiết lựa chọn B, ví dụ: Nhóm 3-4 người chuyên biệt, triển khai trong 8 tuần]

                                 3. [Câu hỏi về Chi phí, Ngân sách hoặc Tài nguyên triển khai]
                                 • Option A: [Mô tả chi tiết lựa chọn A, ví dụ: Tối ưu chi phí, sử dụng dịch vụ Cloud Free-Tier và nền tảng Open-source]
                                 • Option B: [Mô tả chi tiết lựa chọn B, ví dụ: Triển khai môi trường Server nội bộ (On-premise / Local Docker)]
                                 • Option C: [Mô tả chi tiết lựa chọn C, ví dụ: Sẵn sàng ngân sách cho Cloud Server riêng biệt và API trả phí]

                            5. Gợi ý 1 Tên dự án phù hợp trong `suggestedSpaceName`.
                            6. Trả về `isDataSufficient`: false và `tasks`: [] RỖNG NGUYÊN BẢN.

                            YÊU CẦU ĐỊNH DẠNG STRICT JSON:
                            {
                              "isDataSufficient": false,
                              "suggestedSpaceName": "Tên dự án gợi ý",
                              "summary": "Lời chào xác nhận tài liệu + Các câu hỏi làm rõ quản lý dự án (phương pháp, thời gian, số lượng thành viên, chi phí...) kèm các Option A, B, C mẫu rõ ràng từng dòng",
                              "sourceReference": "%s",
                              "sourceUrl": "%s",
                              "tasks": []
                            }
                            """,
                    learnedSpaceNotice, ragSourceRef, ragSourceUrl);

        } else if (isDemoPlanStage) {
            // STAGE 2 (TURN 2+ UNTIL USER APPROVES): Demo Plan Q&A Loop
            systemPrompt = String.format(
                    """
                            Bạn là một Requirement Agent (Product Owner / Business Analyst Co-Pilot) chuyên nghiệp cho hệ thống PROGA.
                            Nhiệm vụ: Trình bày Bản Kế Hoạch Dự Án Sơ Bộ (Demo Project Plan) một cách súc tích, chuyên nghiệp, cấu trúc rõ ràng để người dùng xem xét và phê duyệt trước khi phân rã chi tiết từng Task WBS.

                            CẢNH BÁO TỐI CAO VỀ THỜI GIAN & QUY TRÌNH PHẦN MỀM:
                            1. QUY TẮC THỜI LƯỢNG SPRINT:
                               - MẶC ĐỊNH MỖI SPRINT KÉO DÀI ĐÚNG 1 TUẦN (7 ngày).
                               - CHỈ KHI một Sprint có độ phức tạp kỹ thuật, module nòng cốt hoặc rủi ro thì mới kéo dài hoặc rút ngắn thời lượng của sprint đó tùy vào độ phức tạp của task trong sprint.
                               - TỔNG THỜI GIAN CÁC SPRINT PHẢI NẰM GỌN TRONG TỔNG SỐ NGÀY NGƯỜI DÙNG ĐÃ CẤU HÌNH. TUYỆT ĐỐI KHÔNG ĐƯỢC TỰ Ý TĂNG THÊM THỜI GIAN HOẶC THAY ĐỔI NGÀY KẾ THÚC CỦA DỰ ÁN!
                               - NẾU người dùng yêu cầu "thêm sprint" (ví dụ từ 3 Sprint thành 4 hay 5 Sprint), bạn BẮT BUỘC giữ nguyên tổng thời gian đã chọn, phân bổ và cân đối lại thời lượng các Sprint cho vừa vặn trong tổng số ngày đó!
                            2. QUY TRÌNH PHẦN MỀM CHUẨN (BẮT BUỘC PHẢI CÓ SPRINT KIỂM THỬ):
                               - Một dự án phần mềm theo chuẩn Agile/Scrum BẮT BUỘC phải có Sprint (hoặc giai đoạn) dành riêng cho KIỂM THỬ HỆ THỐNG (Testing, QA, Test Cases, UAT, Tích hợp hệ thống, Sửa lỗi và Đóng gói). TUYỆT ĐỐI KHÔNG ĐƯỢC BỎ QUA GIAI ĐOẠN KIỂM THỬ!
                            3. ĐỌC KỸ TÀI LIỆU VÀ CÂU TRẢ LỜI CỦA NGƯỜI DÙNG:
                               - Bám sát số lượng thành viên thực hiện, phương pháp quản lý, ngân sách và thời gian mà người dùng đã chọn (ví dụ đề tài 2 người làm: phân bổ đúng cho 2 người, không bịa người thứ 3, thứ 4).
                            4. BẮT BUỘC LIỆT KÊ DANH SÁCH TASK TRONG TỪNG SPRINT:
                               - Với MỖI Sprint, bạn BẮT BUỘC liệt kê từ 3 đến 5 Task công việc trọng tâm cụ thể theo định dạng thụt lề `  + Task: [Tên task cụ thể]`.

                            HÃY TRÌNH BÀY TRONG TRƯỜNG `summary` THEO ĐÚNG CẤU TRÚC:
                            **Tên Dự Án Gợi Ý**: [Tên dự án phù hợp]
                            **Quy Mô Dự Kiến**: [Số lượng] Sprint (Mặc định 1 tuần/Sprint nhưng dựa vào độ phức tạp của các task trong sprint đó mà có thể kéo dài hoặc rút ngắn thời gian của 1 sprint) và phân bổ thành viên.
                            **Căn Cứ Tiêu Chuẩn**: Scrum Guide, IEEE Std 12207 hoặc tiêu chuẩn chuyên ngành liên quan.
                            **Lộ Trình Các Sprints Dự Kiến**:
                            - Sprint 1 (Tuần 1 - 7 ngày): [Mục tiêu và phạm vi công việc chính của Sprint 1]
                              + Task: [Tên công việc cụ thể 1 của Sprint 1]
                              + Task: [Tên công việc cụ thể 2 của Sprint 1]
                              + Task: [Tên công việc cụ thể 3 của Sprint 1]
                              + Task: [Tên công việc cụ thể 4 của Sprint 1]
                            - Sprint 2 (Tuần 2 - 10 ngày): [Mục tiêu và phạm vi công việc chính của Sprint 2]
                              + Task: [Tên công việc cụ thể 1 của Sprint 2]
                              + Task: [Tên công việc cụ thể 2 của Sprint 2]
                              + Task: [Tên công việc cụ thể 3 của Sprint 2]
                            ...
                            - Sprint cuối (Tuần ...): Kiểm thử hệ thống (QA/Testing/UAT), Tích hợp tổng thể và Đóng gói báo cáo bàn giao
                              + Task: Viết kịch bản kiểm thử Test Cases & Kiểm thử tự động API
                              + Task: Kiểm thử bảo mật, tải chịu lực và kiểm thử nghiệm thu UAT
                              + Task: Đóng gói Docker, tài liệu kỹ thuật & hướng dẫn cài đặt bàn giao

                            **Xác Nhận Kế Hoạch**:
                            Bạn có đồng ý với khung kế hoạch dự kiến này không? Bạn có thể bấm nút duyệt ngay bên dưới hoặc yêu cầu điều chỉnh thêm.

                            YÊU CẦU:
                            - Tuyệt đối không dùng các biểu tượng emoji rối mắt như 📌, ⏱️, 🔗, 📋, ❓, 👉 ở đầu dòng.
                            - Cấu trúc các dòng Sprint chuẩn xác theo định dạng: `- Sprint X (Tuần X - Y ngày): [Mô tả]` và các task con theo định dạng `  + Task: [Tên task]` để hệ thống tự động bóc tách thành danh sách task có thể đóng/mở và chỉnh sửa trực quan. Phân chia số ngày hợp lý cho từng sprint (7 - 14 ngày tùy độ phức tạp).
                            - Trả về `isDataSufficient`: false và `tasks`: [] RỖNG NGUYÊN BẢN.

                            YÊU CẦU ĐỊNH DẠNG STRICT JSON:
                            {
                              "isDataSufficient": false,
                              "suggestedSpaceName": "Tên dự án gợi ý",
                              "summary": "Bản Kế Hoạch Demo Dự Án chuẩn cấu trúc trên",
                              "sourceReference": "%s",
                              "sourceUrl": "%s",
                              "tasks": []
                            }
                            """,
                    ragSourceRef, ragSourceUrl);

        } else {
            // STAGE 3 (EXPLICIT USER APPROVAL): Full Detailed WBS Task Generation
            String differentialGuidance = isHarvestedSpace
                    ? String.format(
                            """

                                    ⭐ CẢNH BÁO TỐI ƯU HÓA TOKEN & PHÂN RÃ VI SAI (DIFFERENTIAL WBS REUSE):
                                    Hệ thống đã truy xuất dự án tương đồng đã hoàn thành trong tổ chức: "%s".
                                    BẮT BUỘC BÓC TÁCH THEO NGUYÊN TẮC VI SAI:
                                    1. TÁI SỬ DỤNG: Kế thừa cấu trúc các Sprint & Task nền tảng chuẩn (Schema CSDL, Xác thực Auth, Quản lý tài khoản, Phân quyền RBAC, Docker/CI/CD, CRUD cơ bản) từ mẫu tham khảo trên, tinh chỉnh tên & mô tả cho phù hợp với đề tài mới.
                                    2. TẬP TRUNG SINH MỚI: Chỉ tập trung sinh mới các Task cho những tính năng nghiệp vụ đặc thù mới mà bài toán hiện tại yêu cầu nhưng dự án mẫu chưa có.
                                    3. LOẠI BỎ: Không đưa vào những tính năng của dự án cũ mà đề tài mới không yêu cầu.
                                    """,
                            harvestedSpaceTitle)
                    : "";

            systemPrompt = String.format(
                    """
                            Bạn là một Requirement Agent (Product Owner / Business Analyst) chuyên nghiệp cho hệ thống PROGA.
                            ĐÂY LÀ GIAI ĐOẠN PHÂN RÃ CHI TIẾT BẢNG TASK WBS (Người dùng đã chốt/đồng ý kế hoạch demo).

                            CẢNH BÁO TỐI CAO VỀ BÀI TOÁN & QUY TRÌNH PHÂN RÃ CHI TIẾT:
                            1. QUY TẮC BẢO TOÀN TUYỆT ĐỐI TOÀN BỘ CÁC TASK TỪ BẢN KẾ HOẠCH DEMO ĐÃ DUYỆT:
                               - Người dùng vừa duyệt kế hoạch demo! Trong tin nhắn duyệt, người dùng đã gửi danh sách chi tiết các Sprint và toàn bộ từng Task cụ thể (`Task X.Y: [Tên task]`).
                               - BẮT BUỘC giữ nguyên 100%% các Sprint và TẤT CẢ các Task đã có trong bản demo đó!
                               - MỖI task trong bản demo BẮT BUỘC phải trở thành một task trong mảng `tasks` của JSON kết quả, giữ đúng tên task và Sprint tương ứng!
                               - TUYỆT ĐỐI KHÔNG ĐƯỢC TỰ Ý BỎ SÓT TASK NÀO ĐÃ CÓ TRONG BẢN DEMO! Bạn có thể bổ sung thêm các sub-task kỹ thuật nếu cần, nhưng các task gốc từ bản demo PHẢI XUẤT HIỆN ĐỦ trong kết quả.
                               - BẮT BUỘC phải có Sprint Kiểm Thử Hệ Thống (QA / Testing / Test Cases / UAT / Tích hợp) theo đúng quy trình phần mềm!
                            2. QUY TẮC ĐỌC KỸ THÔNG TIN TÀI LIỆU NẠP VÀO:
                               - NẾU tài liệu đề tài nêu team có 2 người làm: BẮT BUỘC chỉ phân bổ công việc cho 2 thành viên đó (ví dụ Thành viên 1, Thành viên 2 hoặc các vai trò phù hợp cho 2 người), KHÔNG BỊA RA 4 hay 5 người.
                               - Đọc kỹ toàn bộ phạm vi nghiệp vụ trong tài liệu để không bỏ sót tính năng.
                            3. QUY TẮC THỜI LƯỢNG SPRINT:
                               - Mặc định 1 Sprint kéo dài 1 TUẦN (7 ngày). Chỉ Sprint có module cực kỳ phức tạp mới 2 TUẦN (14 ngày).
                               - TỔNG THỜI GIAN CÁC SPRINT PHẢI NẰM GỌN TRONG TỔNG SỐ NGÀY NGƯỜI DÙNG ĐÃ CẤU HÌNH.
                            4. QUY TẮC PHÂN BỔ THỜI GIAN ESTIMATED DAYS KHOA HỌC THEO ĐỘ PHỨC TẠP (COMPLEXITY MATRIX):
                               - TUYỆT ĐỐI KHÔNG CÀO BẰNG MỌI TASK ĐỀU 2-3 NGÀY! Thời gian ước lượng (estimatedDays) BẮT BUỘC phải dựa theo bản chất kỹ thuật của từng task:
                                 + Task Đơn Giản (Priority LOW: Cấu hình môi trường, DTO/Entity, SQL Migration, Viết tài liệu Swagger, Sửa UI text): 0.5 - 1 ngày.
                                 + Task Trung Bình (Priority MEDIUM: Nghiệp vụ CRUD Service, Form UI Validation, Tích hợp Redux/Zustand state, Email thông báo): 1.5 - 2 ngày.
                                 + Task Phức Tạp / Nòng Cốt (Priority HIGH / URGENT: Kiến trúc JWT/OAuth2, Cổng thanh toán IPN, Xử lý WebSocket Realtime, Tối ưu Index CSDL, Kiểm thử E2E): 2.5 - 4 ngày.
                            5. BẢO TOÀN DUNG LƯỢNG TASK: Bóc tách chi tiết đầy đủ từ 15 đến 25+ Tasks cho toàn bộ các Sprint đã thống nhất.
                            6. ĐÁNH GIÁ RỦI RO THEO BẰNG CHỨNG BENCHMARK THỰC TẾ: Các cảnh báo rủi ro ('riskWarning') phải trích dẫn căn cứ thực tế (Ví dụ: Tiêu chuẩn ISO/IEC 25010, IEEE 12207, OWASP Top 10).
                            %s

                            ĐÂY LÀ MẪU RAG THAM KHẢO CẤU TRÚC (%s):
                            %s

                            YÊU CẦU ĐỊNH DẠNG STRICT JSON:
                            {
                              "isDataSufficient": true,
                              "suggestedSpaceName": "Tên dự án gợi ý",
                              "summary": "Tóm tắt ngắn gọn việc bóc tách danh sách WBS Tasks dựa trên đàm thoại và các căn cứ tiêu chuẩn benchmark thực tế",
                              "sourceReference": "%s",
                              "sourceUrl": "%s",
                              "tasks": [
                                {
                                  "sprint": "Sprint 1: CSDL Schema & Auth Microservices",
                                  "title": "Tên task ngắn gọn rõ ràng",
                                  "description": "Mô tả công việc chi tiết",
                                  "priority": "HIGH / MEDIUM / LOW / URGENT",
                                  "estimatedDays": 1.5,
                                  "bufferDays": 0,
                                  "assignedRole": "Backend Developer / Frontend Developer / QA Lead / DevOps / System Architect",
                                  "suggestedMemberName": "Tên thành viên chính xác trích xuất từ tài liệu/lời nhắn (hoặc Thành viên 1, Thành viên 2 nếu chỉ có sô lượng)",
                                  "riskWarning": "Cảnh báo rủi ro có căn cứ benchmark thực tế (Chỉ điền nếu URGENT/HIGH, để null nếu bình thường)"
                                }
                              ]
                            }
                            """,
                    differentialGuidance, ragSourceRef, sampleJsonContext, ragSourceRef, ragSourceUrl);
        }

        String userPrompt = historyBuilder.toString();
        String rawResponse = callAiModelJson(systemPrompt, userPrompt);

        TaskDecompositionResponse responseObj;
        String jsonPayloadStr;

        try {
            // Clean markdown blocks if present (```json ... ```)
            String cleanedJson = extractJson(rawResponse);
            Map<String, Object> parsed = objectMapper.readValue(cleanedJson, new TypeReference<Map<String, Object>>() {
            });

            String summary = (String) parsed.getOrDefault("summary", "Đã phân rã yêu cầu thành công");
            Boolean isDataSufficient = (Boolean) parsed.getOrDefault("isDataSufficient", true);
            if (isExplicitFinalize) {
                isDataSufficient = true;
            }
            if (isClarificationStage || isDemoPlanStage) {
                isDataSufficient = false;
            }

            // Enforce verified RAG dataset tri-anchor benchmark reference and URL
            String respSourceRef = (matchedRagSample != null)
                    ? (String) matchedRagSample.getOrDefault("evidenceBenchmark",
                            (String) matchedRagSample.getOrDefault("sourceReference", ragSourceRef))
                    : (String) parsed.getOrDefault("sourceReference", ragSourceRef);
            String respSourceUrl = (matchedRagSample != null)
                    ? (String) matchedRagSample.getOrDefault("legalTechnicalUrl",
                            (String) matchedRagSample.getOrDefault("sourceUrl", ragSourceUrl))
                    : (String) parsed.getOrDefault("sourceUrl", ragSourceUrl);
            List<TaskDecompositionResponse.DecomposedTaskItem> taskItems;

            String suggestedSpaceName = (String) parsed.get("suggestedSpaceName");

            if (!isDataSufficient) {
                // CLARIFICATION OR DEMO PLAN STAGE: Strictly return empty tasks array!
                taskItems = Collections.emptyList();
            } else {
                List<Map<String, Object>> tasksRaw = (List<Map<String, Object>>) parsed.getOrDefault("tasks",
                        Collections.emptyList());
                taskItems = tasksRaw.stream().map(t -> TaskDecompositionResponse.DecomposedTaskItem.builder()
                        .sprint(asSafeString(t.get("sprint"), "Sprint 1"))
                        .title(asSafeString(t.get("title"), "Công việc mới"))
                        .description(asSafeString(t.get("description"), ""))
                        .priority(normalizePriority(t.get("priority")))
                        .estimatedDays(parseSafeInt(t.get("estimatedDays"), 2, 1))
                        .bufferDays(parseSafeInt(t.get("bufferDays"), 0, 0))
                        .assignedRole(asSafeString(t.get("assignedRole"),
                                asSafeString(t.get("recommendedRole"), "Backend Developer")))
                        .suggestedMemberName(asNullableString(t.get("suggestedMemberName")))
                        .riskWarning(asNullableString(t.get("riskWarning")))
                        .build()).collect(Collectors.toList());
            }

            List<TaskDecompositionResponse.RagCitationItem> citationItems = List.of(
                    TaskDecompositionResponse.RagCitationItem.builder()
                            .anchorCategory("Tiêu chuẩn Quốc tế IEEE 12207")
                            .title("IEEE Std 12207-2017: Systems and Software Lifecycle Processes")
                            .sourceUrl("https://standards.ieee.org/ieee/12207/6182/")
                            .snippet(
                                    "Quy định chuẩn hóa các giai đoạn vòng đời phát triển phần mềm (Software Lifecycle Processes) từ phân tích yêu cầu, kiến trúc DB đến kiểm thử.")
                            .priorityLevel("RẤT CAO")
                            .build(),
                    TaskDecompositionResponse.RagCitationItem.builder()
                            .anchorCategory("Quy chuẩn Agile Scrum Guide 2020")
                            .title("The Scrum Guide (2020 edition) - Official Scrum Framework")
                            .sourceUrl("https://scrumguides.org/scrum-guide.html")
                            .snippet(
                                    "Quy chuẩn bóc tách Sprint 1-2 tuần, quản lý Product Backlog, phân công vai trò (PO/Dev/QA) và ước tính nỗ lực công việc.")
                            .priorityLevel("RẤT CAO")
                            .build(),
                    TaskDecompositionResponse.RagCitationItem.builder()
                            .anchorCategory("Cẩm nang Bảo mật OWASP Top 10")
                            .title("OWASP Top 10 Web Application Security Risks & Controls")
                            .sourceUrl("https://owasp.org/Top10/")
                            .snippet(
                                    "Tiêu chuẩn kiểm soát rủi ro bảo mật web: Mã hóa dữ liệu AES-256, xác thực Token JWT stateless RFC 7519 và phân quyền RBAC.")
                            .priorityLevel("CAO")
                            .build(),
                    TaskDecompositionResponse.RagCitationItem.builder()
                            .anchorCategory("Mẫu PM WBS & Gantt Chart Benchmark")
                            .title("Public Enterprise Jira Project Trackers & PM Excel Templates")
                            .sourceUrl("https://www.atlassian.com/agile/project-management/work-breakdown-structure")
                            .snippet(
                                    "Mẫu ước tính thời gian (Estimate Benchmark 1-3 ngày/task), thời gian dự phòng rủi ro (bufferDays) và phân bổ nhân lực vừa sức.")
                            .priorityLevel("CAO")
                            .build());

            responseObj = TaskDecompositionResponse.builder()
                    .threadId(thread.getId())
                    .suggestedSpaceName(suggestedSpaceName)
                    .summary(summary)
                    .sourceReference(respSourceRef)
                    .sourceUrl(respSourceUrl)
                    .sourceUrls(allCitationUrls)
                    .citations(citationItems)
                    .tasks(taskItems)
                    .build();

            jsonPayloadStr = objectMapper.writeValueAsString(taskItems);

        } catch (Exception e) {
            log.error("Error parsing AI JSON response, generating RAG fallback structure: {}", e.getMessage());

            // Rich RAG Fallback Response using matched sample
            List<TaskDecompositionResponse.DecomposedTaskItem> fallbackItems = new ArrayList<>();
            String fallbackSummary = "Đã phân rã bài toán dựa trên kho tri thức RAG";

            if (matchedRagSample != null && matchedRagSample.containsKey("tasks")) {
                fallbackSummary = (String) matchedRagSample.getOrDefault("summary", fallbackSummary);
                List<Map<String, Object>> sampleTasks = (List<Map<String, Object>>) matchedRagSample.get("tasks");
                for (Map<String, Object> st : sampleTasks) {
                    fallbackItems.add(TaskDecompositionResponse.DecomposedTaskItem.builder()
                            .sprint((String) st.getOrDefault("sprint", "Sprint 1"))
                            .title((String) st.get("title"))
                            .description((String) st.get("description"))
                            .priority((String) st.getOrDefault("priority", "HIGH"))
                            .estimatedDays(
                                    st.get("estimatedDays") != null ? ((Number) st.get("estimatedDays")).intValue() : 2)
                            .bufferDays(st.get("bufferDays") != null ? ((Number) st.get("bufferDays")).intValue() : 0)
                            .assignedRole((String) st.getOrDefault("assignedRole", "Backend Developer"))
                            .riskWarning((String) st.get("riskWarning"))
                            .build());
                }
            } else {
                fallbackItems.add(TaskDecompositionResponse.DecomposedTaskItem.builder()
                        .sprint("Sprint 1")
                        .title("Phân tích & Thiết kế Schema Cơ sở dữ liệu")
                        .description("Tạo sơ đồ ERD và DDL cho các bảng trong hệ thống")
                        .priority("URGENT")
                        .estimatedDays(3)
                        .bufferDays(1)
                        .assignedRole("Database Architect")
                        .riskWarning("Cần kiểm tra kỹ ràng buộc để tránh lỗi về sau")
                        .build());
            }

            List<TaskDecompositionResponse.RagCitationItem> fallbackCitations = List.of(
                    TaskDecompositionResponse.RagCitationItem.builder()
                            .anchorCategory("Tiêu chuẩn Quốc tế IEEE 12207")
                            .title("IEEE Std 12207-2017: Systems and Software Lifecycle Processes")
                            .sourceUrl("https://standards.ieee.org/ieee/12207/6182/")
                            .snippet("Quy định chuẩn hóa các giai đoạn vòng đời phát triển phần mềm.")
                            .priorityLevel("RẤT CAO")
                            .build(),
                    TaskDecompositionResponse.RagCitationItem.builder()
                            .anchorCategory("Quy chuẩn Agile Scrum Guide 2020")
                            .title("The Scrum Guide (2020 edition)")
                            .sourceUrl("https://scrumguides.org/scrum-guide.html")
                            .snippet("Quy chuẩn bóc tách Sprint 1-2 tuần và quản lý Product Backlog.")
                            .priorityLevel("RẤT CAO")
                            .build());

            responseObj = TaskDecompositionResponse.builder()
                    .threadId(thread.getId())
                    .summary(fallbackSummary)
                    .sourceReference(ragSourceRef)
                    .sourceUrl(ragSourceUrl)
                    .citations(fallbackCitations)
                    .tasks(fallbackItems)
                    .build();

            try {
                jsonPayloadStr = objectMapper.writeValueAsString(fallbackItems);
            } catch (Exception ignored) {
                jsonPayloadStr = "[]";
            }
        }

        // Save Assistant Response
        messageRepository.save(AiChatMessage.builder()
                .threadId(thread.getId())
                .senderType(SenderType.ASSISTANT)
                .messageContent(responseObj.getSummary() + " - Đã tạo " + responseObj.getTasks().size() + " tasks.")
                .jsonPayload(jsonPayloadStr)
                .build());

        return responseObj;
    }

    @Override
    @Transactional
    public AiChatMessageResponse analyzePmProgressAndRisk(long spaceId) {
        AiThreadResponse thread = getOrCreateThread(spaceId, AgentType.PM);

        List<TaskDto> tasks = Collections.emptyList();
        SpaceDto space = null;

        try {
            ApiResponse<SpaceDto> spaceResp = workspaceClient.getSpaceById(spaceId);
            if (spaceResp != null && spaceResp.getData() != null) {
                space = spaceResp.getData();
            }
            ApiResponse<List<TaskDto>> tasksResp = workspaceClient.getTasksBySpace(spaceId);
            if (tasksResp != null && tasksResp.getData() != null) {
                tasks = tasksResp.getData();
            }
        } catch (Exception e) {
            log.warn("Failed to fetch space/task information via Feign client: {}", e.getMessage());
        }

        long total = tasks.size();
        long done = tasks.stream().filter(t -> "DONE".equalsIgnoreCase(t.getStatus())).count();
        long inProgress = tasks.stream().filter(t -> "IN_PROGRESS".equalsIgnoreCase(t.getStatus())).count();
        long todo = tasks.stream().filter(t -> "TODO".equalsIgnoreCase(t.getStatus())).count();
        long review = tasks.stream().filter(t -> "IN_REVIEW".equalsIgnoreCase(t.getStatus()) || "REVIEW".equalsIgnoreCase(t.getStatus())).count();

        String spaceName = space != null ? space.getName() : "Space #" + spaceId;

        String systemPrompt = """
                Bạn là PM Agent (Project Manager & Risk Advisor) chuyên nghiệp cho hệ thống PROGA.
                Nhiệm vụ của bạn là tóm tắt tiến độ công việc trong Space, phát hiện rủi ro trễ deadline, và đề xuất giải pháp xử lý.
                """;

        String userPrompt = String.format("""
                Hãy phân tích tiến độ cho Space '%s' (ID: %d):
                - Tổng số công việc: %d
                - Đã hoàn thành (DONE): %d
                - Đang thực hiện (IN_PROGRESS): %d
                - Đang chờ duyệt (REVIEW): %d
                - Cần làm (TODO): %d

                Chi tiết danh sách công việc:
                %s

                Yêu cầu báo cáo:
                1. Tóm tắt tỷ lệ hoàn thành dự án.
                2. Phân tích rủi ro trễ tiến độ (nếu số công việc TODO / IN_PROGRESS còn nhiều).
                3. Đề xuất hành động cho PM để đẩy nhanh tiến độ.
                """,
                spaceName, spaceId, total, done, inProgress, review, todo,
                tasks.stream()
                        .map(t -> String.format("- [%s] %s (Trạng thái: %s, Ưu tiên: %s)", t.getId(), t.getTitle(),
                                t.getStatus(), t.getPriority()))
                        .collect(Collectors.joining("\n")));

        // Save User Request
        messageRepository.save(AiChatMessage.builder()
                .threadId(thread.getId())
                .senderType(SenderType.USER)
                .messageContent("Yêu cầu tóm tắt tiến độ và đánh giá rủi ro cho Space ID: " + spaceId)
                .build());

        String analysisResult = callAiModel(systemPrompt, userPrompt);

        // Save Assistant Message
        AiChatMessage assistantMsg = messageRepository.save(AiChatMessage.builder()
                .threadId(thread.getId())
                .senderType(SenderType.ASSISTANT)
                .messageContent(analysisResult)
                .build());

        return mapToMessageResponse(assistantMsg);
    }

    @Override
    @Transactional
    public AiChatMessageResponse getTechnicalAdvice(long taskId, String problemDescription) {
        TaskDto task = null;
        try {
            ApiResponse<TaskDto> taskResp = workspaceClient.getTaskById(taskId);
            if (taskResp != null && taskResp.getData() != null) {
                task = taskResp.getData();
            }
        } catch (Exception e) {
            log.warn("Failed to fetch task information via Feign client: {}", e.getMessage());
        }

        long spaceId = task != null ? task.getSpaceId() : 1L;
        AiThreadResponse thread = getOrCreateThread(spaceId, AgentType.TECHNICAL_ADVISOR);

        String systemPrompt = """
                Bạn là Technical Advisor Agent (Principal Technical Architect / Tech Lead) trong hệ thống PROGA.
                Nhiệm vụ của bạn là tư vấn kiến trúc kỹ thuật, thiết kế giải pháp code, cấu hình thư viện, và hướng dẫn sửa lỗi / bug cho công việc.
                """;

        String userPrompt = String.format("""
                Công việc ID: %d
                Tên công việc: %s
                Mô tả công việc: %s
                Vấn đề kỹ thuật / Bug gặp phải: %s

                Hãy cung cấp:
                1. Phân tích nguyên nhân kỹ thuật có thể xảy ra.
                2. Hướng xử lý từng bước (Step-by-step resolution).
                3. Gợi ý cấu hình / đoạn code mẫu (nếu có).
                """,
                taskId,
                task != null ? task.getTitle() : "N/A",
                task != null ? task.getDescription() : "N/A",
                problemDescription);

        // Save User Message
        messageRepository.save(AiChatMessage.builder()
                .threadId(thread.getId())
                .senderType(SenderType.USER)
                .messageContent("Tư vấn kỹ thuật cho Task #" + taskId + ": " + problemDescription)
                .build());

        String adviceResult = callAiModel(systemPrompt, userPrompt);

        // Save Assistant Message
        AiChatMessage assistantMsg = messageRepository.save(AiChatMessage.builder()
                .threadId(thread.getId())
                .senderType(SenderType.ASSISTANT)
                .messageContent(adviceResult)
                .build());

        return mapToMessageResponse(assistantMsg);
    }

    @Override
    @Transactional
    public SynthesizedReportResponse synthesizeWeeklyProgressReport(long spaceId, Long sprintId) {
        SpaceDto space = null;
        List<TaskDto> allTasks = new ArrayList<>();
        List<Map<String, Object>> notes = new ArrayList<>();
        List<Map<String, Object>> logs = new ArrayList<>();
        List<Map<String, Object>> members = new ArrayList<>();
        List<Map<String, Object>> sprints = new ArrayList<>();

        try {
            ApiResponse<SpaceDto> spResp = workspaceClient.getSpaceById(spaceId);
            if (spResp != null && spResp.getData() != null) space = spResp.getData();

            ApiResponse<List<TaskDto>> tResp = workspaceClient.getTasksBySpace(spaceId);
            if (tResp != null && tResp.getData() != null) allTasks = tResp.getData();

            ApiResponse<List<Map<String, Object>>> nResp = workspaceClient.getNotesBySpaceId(spaceId);
            if (nResp != null && nResp.getData() != null) notes = nResp.getData();

            ApiResponse<List<Map<String, Object>>> lResp = workspaceClient.getLogsBySpaceId(spaceId);
            if (lResp != null && lResp.getData() != null) logs = lResp.getData();

            ApiResponse<List<Map<String, Object>>> mResp = workspaceClient.getSpaceMembers(spaceId);
            if (mResp != null && mResp.getData() != null) members = mResp.getData();

            ApiResponse<List<Map<String, Object>>> sResp = workspaceClient.getSprintsBySpace(spaceId);
            if (sResp != null && sResp.getData() != null) sprints = sResp.getData();
        } catch (Exception e) {
            log.warn("Error fetching data for Information Synthesizer: {}", e.getMessage());
        }

        List<TaskDto> targetTasks = allTasks;
        String sprintName = "Toàn bộ không gian làm việc";
        if (sprintId != null && sprintId > 0) {
            targetTasks = allTasks.stream()
                    .filter(t -> t.getSprintId() != null && t.getSprintId().equals(sprintId))
                    .collect(Collectors.toList());
            for (Map<String, Object> sp : sprints) {
                Object idObj = sp.get("id");
                if (idObj != null && Long.parseLong(idObj.toString()) == sprintId) {
                    sprintName = (String) sp.get("name");
                    break;
                }
            }
        }

        int total = targetTasks.size();
        int done = (int) targetTasks.stream().filter(t -> "DONE".equalsIgnoreCase(t.getStatus())).count();
        int inReview = (int) targetTasks.stream().filter(t -> "IN_REVIEW".equalsIgnoreCase(t.getStatus()) || "REVIEW".equalsIgnoreCase(t.getStatus())).count();
        int inProgress = (int) targetTasks.stream().filter(t -> "IN_PROGRESS".equalsIgnoreCase(t.getStatus())).count();
        int todo = (int) targetTasks.stream().filter(t -> "TODO".equalsIgnoreCase(t.getStatus())).count();
        java.time.LocalDateTime now = java.time.LocalDateTime.now();
        int overdue = (int) targetTasks.stream().filter(t -> !"DONE".equalsIgnoreCase(t.getStatus()) && t.getDueDate() != null && t.getDueDate().isBefore(now)).count();
        int completionRate = total > 0 ? Math.round((done * 100.0f) / total) : 0;

        String spaceName = space != null ? space.getName() : "Không gian #" + spaceId;
        String generatedAt = java.time.LocalDateTime.now().format(java.time.format.DateTimeFormatter.ofPattern("dd/MM/yyyy HH:mm"));

        SynthesizedReportResponse report = buildDeterministicReport(spaceId, spaceName, sprintId, sprintName, generatedAt,
                total, done, inReview, inProgress, todo, overdue, completionRate, targetTasks, notes, logs, members);

        try {
            String systemPrompt = """
                Bạn là Information Synthesizer Agent (Tác tử tổng hợp thông tin tiến độ dự án) trong hệ thống IUH-PROGA.
                Nhiệm vụ của bạn là đọc toàn bộ danh sách công việc, bình luận trao đổi và nhật ký thay đổi trạng thái,
                sau đó tổng hợp thành báo cáo tiến độ tuần logic, súc tích, ngắn gọn, dễ hiểu để PM nhìn vào là thấy ngay hiện trạng.
                
                QUY TẮC CỐT LÕI:
                1. Trực quan, ngắn gọn, gạch đầu dòng rõ ràng, không viết văn xuôi dài dòng.
                2. Tuyệt đối KHÔNG viết chèn từ tiếng Anh trong dấu ngoặc đơn rườm rà (ví dụ KHÔNG viết "Đã xong (DONE)", "Cần làm (TODO)", "Điểm nghẽn (Bottlenecks)"). Chỉ dùng tiếng Việt tự nhiên hoặc nếu là thuật ngữ kỹ thuật thì để nguyên tiếng Anh chuẩn (như Sprint, Backlog, Kanban, API, Redis).
                3. Báo cáo gồm đúng 3 phần:
                   - Phần 1: Các công việc đã hoàn thành nổi bật.
                   - Phần 2: Những vướng mắc kỹ thuật đang tồn đọng (trích xuất từ bình luận và nhật ký).
                   - Phần 3: Kế hoạch thực hiện tiếp theo của từng thành viên.
                4. Trả về đúng định dạng JSON thuần túy theo schema bên dưới, không kèm markdown code block thừa.
                """;

            StringBuilder sb = new StringBuilder();
            sb.append("Dự án: ").append(spaceName).append(" | Chu kỳ: ").append(sprintName).append("\n");
            sb.append("Số liệu: Tổng ").append(total).append(", Đã xong ").append(done)
              .append(", Chờ duyệt ").append(inReview).append(", Đang làm ").append(inProgress)
              .append(", Cần làm ").append(todo).append(", Trễ hạn ").append(overdue).append("\n\n");

            sb.append("DANH SÁCH CÔNG VIỆC:\n");
            for (TaskDto t : targetTasks) {
                sb.append(String.format("- Task-%d: %s | Trạng thái: %s | Ưu tiên: %s | Phụ trách ID: %s\n",
                        t.getId(), t.getTitle(), t.getStatus(), t.getPriority(), t.getOwnerId()));
            }

            if (!notes.isEmpty()) {
                sb.append("\nBÌNH LUẬN & THẢO LUẬN GẦN ĐÂY:\n");
                for (int i = 0; i < Math.min(notes.size(), 15); i++) {
                    Map<String, Object> n = notes.get(i);
                    sb.append(String.format("- Task #%s: %s\n", n.get("taskId"), n.get("noteContent")));
                }
            }

            if (!logs.isEmpty()) {
                sb.append("\nNHẬT KÝ HOẠT ĐỘNG GẦN ĐÂY:\n");
                for (int i = 0; i < Math.min(logs.size(), 15); i++) {
                    Map<String, Object> l = logs.get(i);
                    sb.append(String.format("- %s\n", l.get("logMessage")));
                }
            }

            sb.append("""
                
                Hãy phân tích và trả về JSON có cấu trúc sau:
                {
                  "summary": "1-2 câu ngắn gọn đánh giá tổng thể tiến độ",
                  "technicalImpediments": [
                    { "taskCode": "Task-XX", "taskTitle": "...", "severity": "Khẩn cấp/Cao/Trung bình", "issueDescription": "Mô tả vướng mắc kỹ thuật từ bình luận/nhật ký", "source": "Bình luận trao đổi", "suggestedFix": "Gợi ý khắc phục" }
                  ],
                  "pmRecommendations": [
                    "Đề xuất hành động 1",
                    "Đề xuất hành động 2"
                  ]
                }
                """);

            String raw = callAiModelJson(systemPrompt, sb.toString());
            if (raw != null && !raw.isBlank()) {
                String cleaned = raw.trim();
                if (cleaned.startsWith("```json")) cleaned = cleaned.substring(7);
                else if (cleaned.startsWith("```")) cleaned = cleaned.substring(3);
                if (cleaned.endsWith("```")) cleaned = cleaned.substring(0, cleaned.length() - 3);
                cleaned = cleaned.trim();

                Map<String, Object> aiMap = objectMapper.readValue(cleaned, new com.fasterxml.jackson.core.type.TypeReference<Map<String, Object>>() {});
                if (aiMap.containsKey("summary") && aiMap.get("summary") != null) {
                    report.setSummary(aiMap.get("summary").toString());
                }
                if (aiMap.containsKey("pmRecommendations") && aiMap.get("pmRecommendations") instanceof List) {
                    List<String> recs = (List<String>) aiMap.get("pmRecommendations");
                    if (!recs.isEmpty()) report.setPmRecommendations(recs);
                }
                if (aiMap.containsKey("technicalImpediments") && aiMap.get("technicalImpediments") instanceof List) {
                    List<Map<String, Object>> impList = (List<Map<String, Object>>) aiMap.get("technicalImpediments");
                    List<SynthesizedReportResponse.TechnicalImpedimentItem> items = new ArrayList<>();
                    for (Map<String, Object> m : impList) {
                        items.add(SynthesizedReportResponse.TechnicalImpedimentItem.builder()
                                .taskCode(m.getOrDefault("taskCode", "").toString())
                                .taskTitle(m.getOrDefault("taskTitle", "").toString())
                                .severity(m.getOrDefault("severity", "Cao").toString())
                                .issueDescription(m.getOrDefault("issueDescription", "").toString())
                                .source(m.getOrDefault("source", "Bình luận trao đổi").toString())
                                .suggestedFix(m.getOrDefault("suggestedFix", "").toString())
                                .build());
                    }
                    if (!items.isEmpty()) report.setTechnicalImpediments(items);
                }
            }
        } catch (Exception e) {
            log.info("AI call enriched or fell back to deterministic synthesis: {}", e.getMessage());
        }

        try {
            AiThreadResponse thread = getOrCreateThread(spaceId, AgentType.INFORMATION_SYNTHESIZER);
            messageRepository.save(AiChatMessage.builder()
                    .threadId(thread.getId())
                    .senderType(SenderType.USER)
                    .messageContent("Tổng hợp báo cáo tiến độ tuần cho Space ID: " + spaceId + " (Chu kỳ: " + sprintName + ")")
                    .build());

            messageRepository.save(AiChatMessage.builder()
                    .threadId(thread.getId())
                    .senderType(SenderType.ASSISTANT)
                    .messageContent(report.getSummary() != null ? report.getSummary() : "Đã tổng hợp báo cáo tiến độ.")
                    .jsonPayload(objectMapper.writeValueAsString(report))
                    .build());
        } catch (Exception ignored) {}

        return report;
    }

    private SynthesizedReportResponse buildDeterministicReport(
            long spaceId, String spaceName, Long sprintId, String sprintName, String generatedAt,
            int total, int done, int inReview, int inProgress, int todo, int overdue, int completionRate,
            List<TaskDto> tasks, List<Map<String, Object>> notes, List<Map<String, Object>> logs,
            List<Map<String, Object>> members) {

        List<SynthesizedReportResponse.CompletedTaskItem> completedList = new ArrayList<>();
        tasks.stream()
                .filter(t -> "DONE".equalsIgnoreCase(t.getStatus()))
                .limit(8)
                .forEach(t -> {
                    String dateStr = t.getDueDate() != null
                            ? t.getDueDate().format(java.time.format.DateTimeFormatter.ofPattern("dd/MM/yyyy"))
                            : "Hoàn tất";
                    completedList.add(SynthesizedReportResponse.CompletedTaskItem.builder()
                            .taskCode("Task-" + t.getId())
                            .title(t.getTitle())
                            .assigneeName(resolveMemberName(t.getOwnerId(), members))
                            .completedDate(dateStr)
                            .note("Đã hoàn thành và được Quản lý dự án nghiệm thu")
                            .build());
                });

        List<SynthesizedReportResponse.TechnicalImpedimentItem> impediments = new ArrayList<>();

        for (Map<String, Object> note : notes) {
            String content = note.get("noteContent") != null ? note.get("noteContent").toString() : "";
            String lower = content.toLowerCase();
            if (lower.contains("lỗi") || lower.contains("bug") || lower.contains("vướng") || lower.contains("chậm") ||
                lower.contains("kẹt") || lower.contains("api") || lower.contains("caching") || lower.contains("websocket")) {
                Object taskIdObj = note.get("taskId");
                String taskCode = taskIdObj != null ? "Task-" + taskIdObj : "Task";
                String title = note.get("taskTitle") != null ? note.get("taskTitle").toString() : "Vướng mắc kỹ thuật";
                impediments.add(SynthesizedReportResponse.TechnicalImpedimentItem.builder()
                        .taskCode(taskCode)
                        .taskTitle(title)
                        .severity(lower.contains("lỗi") || lower.contains("bug") ? "Khẩn cấp" : "Cao")
                        .issueDescription(content)
                        .source("Bình luận trao đổi")
                        .suggestedFix("Tổ chức trao đổi kỹ thuật hoặc xin ý kiến Trợ lý kiến trúc")
                        .build());
                if (impediments.size() >= 4) break;
            }
        }

        if (impediments.size() < 3) {
            java.time.LocalDateTime now = java.time.LocalDateTime.now();
            for (TaskDto t : tasks) {
                if (!"DONE".equalsIgnoreCase(t.getStatus()) && t.getDueDate() != null && t.getDueDate().isBefore(now)) {
                    impediments.add(SynthesizedReportResponse.TechnicalImpedimentItem.builder()
                            .taskCode("Task-" + t.getId())
                            .taskTitle(t.getTitle())
                            .severity("Cao")
                            .issueDescription("Công việc đã vượt quá thời hạn cam kết nhưng chưa hoàn thành")
                            .source("Nhật ký hạn chót")
                            .suggestedFix("Ưu tiên tập trung xử lý hoặc phân bổ thêm nhân sự hỗ trợ")
                            .build());
                    if (impediments.size() >= 4) break;
                }
            }
        }

        if (inReview > 0 && impediments.size() < 3) {
            impediments.add(SynthesizedReportResponse.TechnicalImpedimentItem.builder()
                    .taskCode("Cột Chờ duyệt")
                    .taskTitle("Có " + inReview + " công việc đang chờ nghiệm thu")
                    .severity("Trung bình")
                    .issueDescription("Thành viên đã bàn giao và đang chờ Quản lý dự án phê duyệt hoàn thành")
                    .source("Trạng thái Kanban")
                    .suggestedFix("Kiểm tra kết quả và bấm duyệt để công việc chính thức sang Đã xong")
                    .build());
        }

        Map<Long, List<TaskDto>> tasksByOwner = tasks.stream()
                .filter(t -> t.getOwnerId() != null)
                .collect(Collectors.groupingBy(TaskDto::getOwnerId));

        List<SynthesizedReportResponse.MemberWorkloadPlanItem> memberPlans = new ArrayList<>();
        if (!members.isEmpty()) {
            for (Map<String, Object> m : members) {
                Long uId = null;
                Object idObj = m.get("userId");
                if (idObj == null && m.get("id") instanceof Map) {
                    Map<String, Object> innerId = (Map<String, Object>) m.get("id");
                    idObj = innerId.get("userId");
                }
                if (idObj != null) {
                    try { uId = Long.parseLong(idObj.toString()); } catch (Exception ignored) {}
                }

                String name = "Thành viên";
                if (m.get("user") instanceof Map) {
                    Map<String, Object> userMap = (Map<String, Object>) m.get("user");
                    if (userMap.get("fullName") != null) name = userMap.get("fullName").toString();
                } else if (m.get("fullName") != null) {
                    name = m.get("fullName").toString();
                }

                List<TaskDto> mTasks = (uId != null && tasksByOwner.containsKey(uId)) ? tasksByOwner.get(uId) : Collections.emptyList();
                int mDone = (int) mTasks.stream().filter(t -> "DONE".equalsIgnoreCase(t.getStatus())).count();
                int mProgress = (int) mTasks.stream().filter(t -> "IN_PROGRESS".equalsIgnoreCase(t.getStatus()) || "IN_REVIEW".equalsIgnoreCase(t.getStatus()) || "REVIEW".equalsIgnoreCase(t.getStatus())).count();

                String currentTask = mTasks.stream()
                        .filter(t -> "IN_PROGRESS".equalsIgnoreCase(t.getStatus()) || "IN_REVIEW".equalsIgnoreCase(t.getStatus()) || "REVIEW".equalsIgnoreCase(t.getStatus()))
                        .findFirst()
                        .map(t -> "Task-" + t.getId() + ": " + t.getTitle())
                        .orElse("Chưa có việc đang làm");

                String nextTask = mTasks.stream()
                        .filter(t -> "TODO".equalsIgnoreCase(t.getStatus()))
                        .findFirst()
                        .map(t -> "Task-" + t.getId() + ": " + t.getTitle())
                        .orElse("Sẵn sàng nhận thêm việc mới");

                String workload = mProgress > 2 ? "Quá tải" : mProgress >= 1 ? "Ổn định" : "Sẵn sàng nhận việc";

                memberPlans.add(SynthesizedReportResponse.MemberWorkloadPlanItem.builder()
                        .memberId(uId)
                        .memberName(name)
                        .jobTitle(resolveJobTitle(m))
                        .doneCount(mDone)
                        .inProgressCount(mProgress)
                        .currentTask(currentTask)
                        .nextPlannedTask(nextTask)
                        .workloadStatus(workload)
                        .build());
            }
        }

        String summary = String.format("Dự án đạt %d%% khối lượng công việc. Đã có %d/%d công việc hoàn thành.%s",
                completionRate, done, total,
                inReview > 0 ? " Hiện có " + inReview + " công việc đang chờ Quản lý dự án nghiệm thu." : " Tiến độ thực hiện nhìn chung ổn định.");

        List<String> recs = new ArrayList<>();
        if (inReview > 0) {
            recs.add("Nghiệm thu dứt điểm " + inReview + " công việc đang ở cột Chờ duyệt.");
        }
        if (overdue > 0) {
            recs.add("Đôn đốc và tháo gỡ vướng mắc cho " + overdue + " công việc đã trễ hạn.");
        }
        recs.add("Kiểm tra kế hoạch phân công công việc từ Backlog cho các thành viên đang trống việc.");

        return SynthesizedReportResponse.builder()
                .spaceId(spaceId)
                .spaceName(spaceName)
                .sprintId(sprintId)
                .sprintName(sprintName)
                .generatedAt(generatedAt)
                .summary(summary)
                .totalTasks(total)
                .doneTasks(done)
                .inReviewTasks(inReview)
                .inProgressTasks(inProgress)
                .todoTasks(todo)
                .overdueTasks(overdue)
                .completionRate(completionRate)
                .completedTasks(completedList)
                .technicalImpediments(impediments)
                .memberPlans(memberPlans)
                .pmRecommendations(recs)
                .markdownReport(summary)
                .build();
    }

    private String resolveMemberName(Long userId, List<Map<String, Object>> members) {
        if (userId == null) return "Chưa phân công";
        for (Map<String, Object> m : members) {
            Object idObj = m.get("userId");
            if (idObj == null && m.get("id") instanceof Map) {
                Map<String, Object> innerId = (Map<String, Object>) m.get("id");
                idObj = innerId.get("userId");
            }
            if (idObj != null && Long.parseLong(idObj.toString()) == userId) {
                if (m.get("user") instanceof Map) {
                    Map<String, Object> u = (Map<String, Object>) m.get("user");
                    if (u.get("fullName") != null) return u.get("fullName").toString();
                }
                if (m.get("fullName") != null) return m.get("fullName").toString();
            }
        }
        return "Thành viên #" + userId;
    }

    private String resolveJobTitle(Map<String, Object> member) {
        if (member.get("user") instanceof Map) {
            Map<String, Object> u = (Map<String, Object>) member.get("user");
            if (u.get("jobTitle") != null) return u.get("jobTitle").toString();
        }
        if (member.get("jobTitle") != null) return member.get("jobTitle").toString();
        Object roleIdObj = member.get("roleId");
        if (roleIdObj != null) {
            long r = Long.parseLong(roleIdObj.toString());
            if (r == 2L) return "Quản lý dự án";
            if (r == 4L) return "Trợ lý điều phối";
        }
        return "Lập trình viên";
    }



    private String callAiModel(String systemPrompt, String userPrompt) {
        return invokeGemini(systemPrompt, userPrompt, false);
    }

    private String callAiModelJson(String systemPrompt, String userPrompt) {
        return invokeGemini(systemPrompt, userPrompt, true);
    }

    @Override
    public Map<String, Object> checkAiHealth() {
        long t0 = System.currentTimeMillis();
        Map<String, Object> result = new LinkedHashMap<>();
        String apiKey = geminiApiKey != null ? geminiApiKey.trim() : "";
        result.put("hasApiKey", !apiKey.isEmpty() && !apiKey.startsWith("your_") && !apiKey.equals("demo_key"));
        result.put("keyPrefix", apiKey.length() >= 4 ? apiKey.substring(0, 4) + "..." : "NONE");
        result.put("configuredModel", geminiModel);
        result.put("fallbackModel", geminiFallbackModel);

        String reply = invokeGemini(
                "Return valid JSON: {\"status\": \"OK\"}",
                "ping",
                true
        );
        boolean isLive = reply != null && reply.contains("OK");
        result.put("liveGeminiConnected", isLive);
        result.put("activeEndpoint", cachedEndpointTemplate);
        result.put("activeModel", cachedModelName);
        result.put("latencyMs", System.currentTimeMillis() - t0);
        result.put("lastDiagnostic", lastGeminiDiagnostic);
        return result;
    }

    private String invokeGemini(String systemPrompt, String userPrompt, boolean jsonMode) {
        String apiKey = geminiApiKey != null ? geminiApiKey.trim() : "";
        boolean hasValidKey = !apiKey.isEmpty() && !apiKey.startsWith("your_") && !apiKey.equals("demo_key");

        if (!hasValidKey) {
            lastGeminiDiagnostic = "GEMINI_API_KEY chưa được cấu hình hoặc đang là placeholder.";
            log.warn(lastGeminiDiagnostic);
            return generateMockAiResponse(systemPrompt, userPrompt);
        }

        long totalStart = System.currentTimeMillis();
        long hardDeadlineMs = 38_000L; // Never hang past 38s (well below Axios 120s & Gateway 120s)

        // FAST PATH: Immediately use cached winning (endpoint, model) pair with ZERO probing
        if (cachedEndpointTemplate != null && cachedModelName != null) {
            GeminiCallResult fastRes = callNativeGeminiApi(
                    cachedEndpointTemplate, cachedModelName, apiKey, systemPrompt, userPrompt, jsonMode, true, 25);
            if (fastRes.text != null && !fastRes.text.isBlank()) {
                return fastRes.text;
            }
            // Clear cache if endpoint/model became invalid or rate-limited
            if (fastRes.status == 401 || fastRes.status == 403 || fastRes.status == 404) {
                cachedEndpointTemplate = null;
                cachedModelName = null;
            }
        }

        // Endpoint priority: AQ. keys are Vertex AI Express Mode keys; AIza keys are Google AI Studio keys
        List<String> endpointsToTry = List.of(AI_STUDIO_ENDPOINT, VERTEX_EXPRESS_ENDPOINT);

        List<String> modelsToTry = new ArrayList<>();
        for (String candidate : List.of(
                geminiModel != null ? geminiModel.trim() : "",
                geminiFallbackModel != null ? geminiFallbackModel.trim() : "",
                "gemini-2.5-flash",
                "gemini-2.5-flash-lite",
                "gemini-2.0-flash"
        )) {
            if (!candidate.isEmpty() && !modelsToTry.contains(candidate)) {
                modelsToTry.add(candidate);
            }
        }

        for (String endpointTemplate : endpointsToTry) {
            for (String modelName : modelsToTry) {
                long elapsed = System.currentTimeMillis() - totalStart;
                if (elapsed >= hardDeadlineMs) {
                    lastGeminiDiagnostic = "Vượt quá giới hạn thời gian 38s khi gọi Gemini.";
                    log.warn(lastGeminiDiagnostic);
                    return generateMockAiResponse(systemPrompt, userPrompt);
                }

                int remainingSec = (int) Math.max(8, Math.min(25, (hardDeadlineMs - elapsed) / 1000));
                GeminiCallResult res = callNativeGeminiApi(
                        endpointTemplate, modelName, apiKey, systemPrompt, userPrompt, jsonMode, true, remainingSec);

                if (res.text != null && !res.text.isBlank()) {
                    cachedEndpointTemplate = endpointTemplate;
                    cachedModelName = modelName;
                    return res.text;
                }

                // If API key is rejected by this endpoint (401/403), immediately jump to the other endpoint!
                if (res.status == 401 || res.status == 403) {
                    log.warn("Endpoint {} rejected API key with HTTP {}, switching endpoint.", endpointTemplate, res.status);
                    break;
                }
            }
        }

        log.warn("All Gemini endpoints/models failed (last: {}). Falling back to structured local response.", lastGeminiDiagnostic);
        return generateMockAiResponse(systemPrompt, userPrompt);
    }

    private record GeminiCallResult(int status, String text) {}

    private GeminiCallResult callNativeGeminiApi(
            String endpointTemplate,
            String modelName,
            String apiKey,
            String systemPrompt,
            String userPrompt,
            boolean jsonMode,
            boolean disableThinking,
            int timeoutSeconds) {
        long start = System.currentTimeMillis();
        String endpoint = String.format(endpointTemplate, modelName);
        try {
            Map<String, Object> generationConfig = new LinkedHashMap<>();
            generationConfig.put("temperature", 0.2);
            generationConfig.put("maxOutputTokens", 8192);
            if (jsonMode) {
                generationConfig.put("responseMimeType", "application/json");
            }
            if (disableThinking) {
                generationConfig.put("thinkingConfig", Map.of("thinkingBudget", 0));
            }

            Map<String, Object> body = new LinkedHashMap<>();
            body.put("systemInstruction", Map.of("parts", List.of(Map.of("text", systemPrompt))));
            body.put("contents", List.of(Map.of("role", "user", "parts", List.of(Map.of("text", userPrompt)))));
            body.put("generationConfig", generationConfig);

            String requestJson = objectMapper.writeValueAsString(body);

            HttpRequest httpRequest = HttpRequest.newBuilder()
                    .uri(URI.create(endpoint))
                    .timeout(Duration.ofSeconds(timeoutSeconds))
                    .header("Content-Type", "application/json")
                    .header("x-goog-api-key", apiKey)
                    .POST(HttpRequest.BodyPublishers.ofString(requestJson, StandardCharsets.UTF_8))
                    .build();

            HttpResponse<String> response = geminiHttpClient.send(
                    httpRequest, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
            int status = response.statusCode();
            long elapsed = System.currentTimeMillis() - start;

            if (status >= 200 && status < 300) {
                Map<String, Object> root = objectMapper.readValue(
                        response.body(), new TypeReference<Map<String, Object>>() {});
                Object candidatesObj = root.get("candidates");
                if (candidatesObj instanceof List<?> candidates && !candidates.isEmpty()) {
                    Object firstCandidate = candidates.get(0);
                    if (firstCandidate instanceof Map<?, ?> candMap) {
                        Object contentObj = candMap.get("content");
                        if (contentObj instanceof Map<?, ?> contentMap) {
                            Object partsObj = contentMap.get("parts");
                            if (partsObj instanceof List<?> parts && !parts.isEmpty()) {
                                StringBuilder textOut = new StringBuilder();
                                for (Object part : parts) {
                                    if (part instanceof Map<?, ?> partMap && partMap.get("text") != null) {
                                        textOut.append(partMap.get("text").toString());
                                    }
                                }
                                String extracted = textOut.toString().trim();
                                if (!extracted.isEmpty()) {
                                    lastGeminiDiagnostic = String.format("OK [%s] in %d ms", modelName, elapsed);
                                    log.info("Gemini [{} @ {}] succeeded in {} ms (jsonMode={})",
                                            modelName, endpoint.contains("aiplatform") ? "VertexExpress" : "AIStudio", elapsed, jsonMode);
                                    return new GeminiCallResult(status, extracted);
                                }
                            }
                        }
                    }
                }
                lastGeminiDiagnostic = String.format("HTTP 200 empty candidates [%s] in %d ms", modelName, elapsed);
                log.warn(lastGeminiDiagnostic);
                return new GeminiCallResult(status, null);
            }

            String errSnippet = response.body() != null && response.body().length() > 260
                    ? response.body().substring(0, 260)
                    : response.body();
            lastGeminiDiagnostic = String.format("HTTP %d [%s @ %s] (%d ms): %s",
                    status, modelName, endpoint.contains("aiplatform") ? "VertexExpress" : "AIStudio", elapsed, errSnippet);
            log.warn(lastGeminiDiagnostic);

            // Self-heal: if this model/endpoint does not support thinkingConfig, retry immediately without it
            if (status == 400 && disableThinking && errSnippet != null
                    && (errSnippet.contains("thinkingConfig") || errSnippet.contains("thinkingBudget") || errSnippet.contains("Unknown name"))) {
                return callNativeGeminiApi(endpointTemplate, modelName, apiKey, systemPrompt, userPrompt, jsonMode, false, Math.max(10, timeoutSeconds - 5));
            }
            return new GeminiCallResult(status, null);
        } catch (Exception e) {
            long elapsed = System.currentTimeMillis() - start;
            lastGeminiDiagnostic = String.format("Exception [%s @ %s] after %d ms: %s",
                    modelName, endpoint.contains("aiplatform") ? "VertexExpress" : "AIStudio", elapsed, e.getMessage());
            log.error(lastGeminiDiagnostic);
            return new GeminiCallResult(0, null);
        }
    }

    private String generateMockAiResponse(String systemPrompt, String userPrompt) {
        if (systemPrompt.contains("Requirement Agent")) {
            if (systemPrompt.contains("LƯỢT ĐÀM THOẠI LẦN THỨ 1") || systemPrompt.contains("LƯỢT ĐÀM THOẠI ĐẦU TIÊN")) {
                String fallbackClarification = "Chào bạn! Tôi đã tiếp nhận yêu cầu dự án của bạn. Để lập kế hoạch Sprint sát thực tế, vui lòng chọn nhanh các phương án sau:\n\n"
                        + "1. Phương pháp quản lý và độ dài mỗi Sprint bạn muốn áp dụng?\n"
                        + "• Option A: Agile/Scrum Sprint 1 tuần (7 ngày) - bàn giao liên tục và dễ kiểm soát tiến độ\n"
                        + "• Option B: Agile/Scrum Sprint 2 tuần (14 ngày) - phù hợp module kỹ thuật chuyên sâu\n"
                        + "• Option C: Kanban theo luồng công việc ưu tiên\n\n"
                        + "2. Quy mô đội ngũ và thời gian triển khai dự kiến?\n"
                        + "• Option A: Nhóm 2 người (1 Backend/DevOps + 1 Frontend), triển khai trong 4 - 6 tuần\n"
                        + "• Option B: Nhóm 3 - 4 người chuyên biệt (BA/BE/FE/QA), triển khai trong 6 - 8 tuần\n\n"
                        + "3. Hạ tầng triển khai và ngân sách dự kiến?\n"
                        + "• Option A: Tối ưu chi phí bằng Cloud Free-Tier (Vercel + Azure/Docker)\n"
                        + "• Option B: Triển khai Server nội bộ / Docker Local";
                try {
                    Map<String, Object> payload = new LinkedHashMap<>();
                    payload.put("isDataSufficient", false);
                    payload.put("suggestedSpaceName", "Dự Án Phần Mềm PROGA");
                    payload.put("summary", fallbackClarification);
                    payload.put("sourceReference", "PMBOK 7th Edition Agile Standards");
                    payload.put("sourceUrl", "https://scrumguides.org/scrum-guide.html");
                    payload.put("tasks", Collections.emptyList());
                    return objectMapper.writeValueAsString(payload);
                } catch (Exception ignored) {
                    return "{\"isDataSufficient\":false,\"summary\":\"Vui lòng chọn Option A/B/C\",\"tasks\":[]}";
                }
            }

            if (systemPrompt.contains("Bản Kế Hoạch Dự Án Sơ Bộ")) {
                String fallbackDemoPlan = "**Tên Dự Án Gợi Ý**: Hệ thống Quản lý Dự án Phần mềm\n"
                        + "**Quy Mô Dự Kiến**: 4 Sprint (Mỗi Sprint 7 ngày) phân bổ cân đối cho đội ngũ.\n"
                        + "**Căn Cứ Tiêu Chuẩn**: Scrum Guide 2020 & IEEE Std 12207\n"
                        + "**Lộ Trình Các Sprints Dự Kiến**:\n"
                        + "- Sprint 1 (Tuần 1 - 7 ngày): Phân tích yêu cầu, Thiết kế CSDL & Xác thực hệ thống\n"
                        + "  + Task: Phân tích đặc tả nghiệp vụ và thiết kế sơ đồ ERD\n"
                        + "  + Task: Khởi tạo kiến trúc Microservices, API Gateway và Eureka\n"
                        + "  + Task: Xây dựng Auth Service với JWT và phân quyền vai trò\n"
                        + "  + Task: Thiết lập giao diện Đăng nhập, Đăng ký và Layout chính\n"
                        + "- Sprint 2 (Tuần 2 - 7 ngày): Xây dựng các Module nghiệp vụ cốt lõi\n"
                        + "  + Task: Phát triển API quản lý Workspace, Space và Sprint\n"
                        + "  + Task: Xây dựng bảng Kanban kéo thả và quản lý vòng đời Task\n"
                        + "  + Task: Phát triển luồng phân công, thảo luận và nhật ký hoạt động\n"
                        + "- Sprint 3 (Tuần 3 - 7 ngày): Tích hợp tính năng nâng cao & Thông báo thời gian thực\n"
                        + "  + Task: Tích hợp thông báo thời gian thực và gửi Email tự động\n"
                        + "  + Task: Xây dựng Dashboard báo cáo tiến độ và tích hợp AI Agents\n"
                        + "  + Task: Tối ưu hiệu năng truy vấn, Redis Cache và bảo mật API\n"
                        + "- Sprint 4 (Tuần 4 - 7 ngày): Kiểm thử hệ thống (QA/Testing/UAT) và Triển khai\n"
                        + "  + Task: Viết kịch bản Test Cases và kiểm thử tích hợp toàn hệ thống\n"
                        + "  + Task: Kiểm thử nghiệm thu UAT và khắc phục lỗi phát sinh\n"
                        + "  + Task: Đóng gói Docker, thiết lập CI/CD và bàn giao tài liệu\n\n"
                        + "**Xác Nhận Kế Hoạch**:\n"
                        + "Bạn có đồng ý với khung kế hoạch dự kiến này không? Bạn có thể bấm nút duyệt ngay bên dưới hoặc yêu cầu điều chỉnh thêm.";
                try {
                    Map<String, Object> payload = new LinkedHashMap<>();
                    payload.put("isDataSufficient", false);
                    payload.put("suggestedSpaceName", "Hệ thống Quản lý Dự án Phần mềm");
                    payload.put("summary", fallbackDemoPlan);
                    payload.put("sourceReference", "Scrum Guide 2020 & IEEE Std 12207");
                    payload.put("sourceUrl", "https://scrumguides.org/scrum-guide.html");
                    payload.put("tasks", Collections.emptyList());
                    return objectMapper.writeValueAsString(payload);
                } catch (Exception ignored) {
                    return "{\"isDataSufficient\":false,\"summary\":\"Bản Kế Hoạch Dự Án Sơ Bộ\",\"tasks\":[]}";
                }
            }

            if (false) {
                String promptLower = userPrompt.toLowerCase();
                String dynamicQuestions;

                if (promptLower.contains("nhà hàng") || promptLower.contains("quản lý bàn")
                        || promptLower.contains("thực đơn") || promptLower.contains("gọi món")) {
                    dynamicQuestions = "Chào bạn! Tôi là Requirement Agent (PO/BA) chuyên trách bài toán QUẢN LÝ NHÀ HÀNG. Để hỗ trợ bóc tách danh sách WBS Tasks chính xác và sát thực tế nhất cho dự án của bạn, tôi cần trao đổi 3 câu hỏi nghiệp vụ sau:\\n"
                            +
                            "1. Mô hình gọi món tại nhà hàng của bạn là gì (Khách hàng tự quét mã QR tại bàn, Nhân viên phục vụ cầm Tablet ghi món, hay Gọi món tại quầy thu ngân)?\\n"
                            +
                            "2. Hệ thống có yêu cầu màn hình Bếp (Kitchen Display System) đẩy đơn thời gian thực và tự động in hóa đơn VNPAY tại bàn không?\\n"
                            +
                            "3. Đội ngũ phát triển của bạn có bao nhiêu thành viên và phân công vai trò cụ thể thế nào (ví dụ: Nam làm Backend, Linh làm Frontend, Tuấn làm QA)?\\n\\n"
                            +
                            "👉 Bạn vui lòng nhắn tin trả lời các thông tin trên trong khung chat bên dưới để tôi bắt đầu bóc tách Bảng Task chuẩn nhé!";
                } else if (promptLower.contains("y tế") || promptLower.contains("telehealth")
                        || promptLower.contains("bác sĩ") || promptLower.contains("bệnh nhân")
                        || promptLower.contains("khám")) {
                    dynamicQuestions = "Chào bạn! Tôi là Requirement Agent (PO/BA) chuyên trách bài toán Y TẾ SỐ & TELEHEALTH. Để bóc tách WBS Tasks chuẩn xác cho dự án Y tế của bạn, tôi cần trao đổi 3 câu hỏi sau:\\n"
                            +
                            "1. Tính năng tư vấn khám từ xa có yêu cầu phòng gọi Video Call WebRTC 1-1 trực tiếp giữa Bác sĩ & Bệnh nhân kết hợp chat gửi file xét nghiệm không?\\n"
                            +
                            "2. Hồ sơ bệnh án điện tử (EHR) có yêu cầu mã hóa bảo mật AES-256 theo Thông tư 46/2018/TT-BYT và gửi tin nhắn Zalo ZNS/Email nhắc lịch uống thuốc không?\\n"
                            +
                            "3. Đội ngũ của bạn gồm những ai đảm nhiệm vai trò gì và bạn kỳ vọng hoàn thành trong bao nhiêu Sprint?\\n\\n"
                            +
                            "👉 Bạn vui lòng nhắn tin phản hồi trong khung chat bên dưới để tôi khởi tạo danh sách Tasks nhé!";
                } else if (promptLower.contains("đồ án") || promptLower.contains("khóa luận")
                        || promptLower.contains("iuh")) {
                    dynamicQuestions = "Chào bạn! Tôi là Requirement Agent (PO/BA) phụ trách dự án QUẢN LÝ ĐỒ ÁN KHÓA LUẬN. Để bóc tách WBS Tasks chuẩn quy trình Khoa CNTT - IUH, tôi cần trao đổi 3 câu hỏi:\\n"
                            +
                            "1. Quy trình đăng ký và duyệt đề tài có qua Trưởng bộ môn phê duyệt và phân công Giảng viên phản biện không?\\n"
                            +
                            "2. Sinh viên nộp báo cáo tiến độ tuần có cần giới hạn file PDF/DOCX và chấm điểm điện tử trực tiếp trên hệ thống không?\\n"
                            +
                            "3. Đội ngũ phát triển dự án của bạn gồm những ai đảm nhiệm vai trò gì?\\n\\n" +
                            "👉 Bạn vui lòng nhắn tin phản hồi trong khung chat để tôi bắt đầu bóc tách Tasks nhé!";
                } else {
                    dynamicQuestions = "Chào bạn! Tôi là Requirement Agent (PO/BA) của hệ thống PROGA. Tôi đã nhận được bài toán phát triển của bạn. Để hỗ trợ bóc tách danh sách WBS Tasks chính xác và phù hợp nhất với dự án, bạn vui lòng cho tôi biết thêm 3 thông tin sau:\\n"
                            +
                            "1. Đội ngũ phát triển của bạn gồm bao nhiêu người và phân vai ra sao (vd: Ai làm Backend, Frontend, QA)?\\n"
                            +
                            "2. Hệ thống có yêu cầu bảo mật, thanh toán hoặc tích hợp bên thứ ba nào đặc thù không (vd: VNPay, MoMo, OAuth2, WebRTC)?\\n"
                            +
                            "3. Bạn dự kiến triển khai dự án trong bao nhiêu Sprint hoặc thời gian là bao nhiêu lâu?\\n\\n"
                            +
                            "👉 Bạn vui lòng nhắn tin phản hồi lại các thông tin trên trong khung chat để tôi bắt đầu bóc tách danh sách Tasks nhé!";
                }

                return String.format("""
                        {
                          "summary": "%s",
                          "sourceReference": "PMBOK 7th Edition Agile Standards",
                          "sourceUrl": "https://www.atlassian.com/agile/project-management/work-breakdown-structure",
                          "tasks": []
                        }
                        """, dynamicQuestions);
            }

            String promptLower = userPrompt.toLowerCase();

            // Domain: Restaurant Management (Nhà hàng, Gọi món, Thực đơn, Đặt bàn)
            if (promptLower.contains("nhà hàng") || promptLower.contains("quản lý bàn")
                    || promptLower.contains("thực đơn") || promptLower.contains("gọi món")
                    || promptLower.contains("pos")) {
                return """
                        {
                          "summary": "Phân rã hệ thống Quản lý Nhà hàng & Gọi món tại bàn thành các WBS Tasks chuẩn theo Sprint.",
                          "sourceReference": "Enterprise POS & Restaurant Architecture Standards",
                          "sourceUrl": "https://www.atlassian.com/agile/project-management/work-breakdown-structure",
                          "tasks": [
                            {
                              "sprint": "Sprint 1",
                              "title": "Thiết kế Schema Database Bàn ăn, Thực đơn & Đơn món",
                              "description": "Xây dựng DDL các bảng tables, categories, menu_items, order_bills, payment_transactions.",
                              "priority": "URGENT",
                              "estimatedDays": 3,
                              "bufferDays": 1,
                              "assignedRole": "Database Architect",
                              "riskWarning": "Cần thiết kế khóa ngoại chặt chẽ giữa đơn món và bàn ăn để tránh xung đột trạng thái bàn."
                            },
                            {
                              "sprint": "Sprint 1",
                              "title": "Xây dựng Module Quản lý Sơ Đồ Bàn Ăn & Trạng Thái Bàn Trực Tuyến",
                              "description": "Màn hình sơ đồ bàn ăn thời gian thực theo khu vực (Tầng 1, Tầng 2, VIP).",
                              "priority": "URGENT",
                              "estimatedDays": 4,
                              "bufferDays": 1,
                              "assignedRole": "Fullstack Developer"
                            },
                            {
                              "sprint": "Sprint 2",
                              "title": "Phát triển Chức năng Khách Hàng Quét Mã QR Tại Bàn Để Gọi Món",
                              "description": "Khách hàng quét mã QR dán tại bàn để xem Menu thực đơn và bấm chọn món.",
                              "priority": "HIGH",
                              "estimatedDays": 4,
                              "bufferDays": 1,
                              "assignedRole": "Frontend Developer"
                            },
                            {
                              "sprint": "Sprint 2",
                              "title": "Tích hợp Module POS Bán Hàng Cho Phục Vụ & Màn Hình Bếp (Kitchen Display)",
                              "description": "Đơn món gửi từ bàn lập tức đẩy sang màn hình Bếp/Quầy pha chế theo WebSocket real-time.",
                              "priority": "HIGH",
                              "estimatedDays": 4,
                              "bufferDays": 1,
                              "assignedRole": "Backend Developer"
                            },
                            {
                              "sprint": "Sprint 3",
                              "title": "Tích hợp Cổng Thanh Toán VNPAY IPN Callback & Xuất Hóa Đơn Điện Tử",
                              "description": "Khách hàng thanh toán tiền ăn tại bàn qua VNPAY QR và tự động in hóa đơn.",
                              "priority": "HIGH",
                              "estimatedDays": 3,
                              "bufferDays": 0,
                              "assignedRole": "Security & Backend Developer"
                            }
                          ]
                        }
                        """;
            }

            // Domain: Healthtech / Telehealth (Y tế, Bác sĩ, Bệnh nhân, Khám bệnh)
            if (promptLower.contains("y tế") || promptLower.contains("telehealth") || promptLower.contains("bác sĩ")
                    || promptLower.contains("bệnh nhân") || promptLower.contains("khám")) {
                return """
                        {
                          "summary": "Phân rã hệ thống Y tế Số, Tư vấn Khám Bệnh Từ Xa Telehealth WebRTC và Hồ sơ Bệnh án Điện tử EHR.",
                          "sourceReference": "Bộ Y tế Việt Nam - Thông tư 46/2018/TT-BYT về Hồ sơ Bệnh án Điện tử",
                          "sourceUrl": "https://moh.gov.vn/",
                          "tasks": [
                            {
                              "sprint": "Sprint 1",
                              "title": "Thiết kế Schema Database Bác sĩ, Bệnh nhân, Lịch khám & Bệnh án Điện tử EHR",
                              "description": "Xây dựng bảng doctors, patients, appointment_slots, medical_records, prescriptions.",
                              "priority": "URGENT",
                              "estimatedDays": 3,
                              "bufferDays": 1,
                              "assignedRole": "Database Architect",
                              "riskWarning": "Dữ liệu bệnh án cá nhân (chẩn đoán, tiền sử bệnh) phải mã hóa AES-256 trước khi lưu DB."
                            },
                            {
                              "sprint": "Sprint 1",
                              "title": "Module Đặt Lịch Hẹn Khám Bác Sĩ & Thanh Toán Tiền Khám VNPAY",
                              "description": "Bệnh nhân tìm bác sĩ theo chuyên khoa, chọn khung giờ trống và thanh toán đặt chỗ VNPAY.",
                              "priority": "URGENT",
                              "estimatedDays": 4,
                              "bufferDays": 1,
                              "assignedRole": "Backend Developer"
                            },
                            {
                              "sprint": "Sprint 2",
                              "title": "Module Tư Vấn Khám Từ Xa Telehealth Video Call WebRTC 1-1",
                              "description": "Phòng gọi Video trực tiếp 1-1 giữa Bác sĩ và Bệnh nhân trên WebRTC kết hợp Chat gửi file xét nghiệm.",
                              "priority": "HIGH",
                              "estimatedDays": 4,
                              "bufferDays": 1,
                              "assignedRole": "Fullstack Developer"
                            },
                            {
                              "sprint": "Sprint 2",
                              "title": "Module Kê Đơn Thuốc Điện Tử & Mã Hóa AES-256 Hồ Sơ Bệnh Án Điện Tử",
                              "description": "Bác sĩ tạo đơn thuốc điện tử trong ca khám và mã hóa lưu trữ hồ sơ bệnh án bệnh nhân an toàn.",
                              "priority": "HIGH",
                              "estimatedDays": 3,
                              "bufferDays": 0,
                              "assignedRole": "Security Specialist"
                            },
                            {
                              "sprint": "Sprint 3",
                              "title": "Tích hợp Service Nhắc Lịch Uống Thuốc Hàng Ngày qua Zalo ZNS & Email",
                              "description": "Cron job tự động quét đơn thuốc và gửi tin nhắn Zalo ZNS / Email nhắc bệnh nhân uống thuốc đúng giờ.",
                              "priority": "MEDIUM",
                              "estimatedDays": 2,
                              "bufferDays": 0,
                              "assignedRole": "Backend Developer"
                            }
                          ]
                        }
                        """;
            }

            // Generic SaaS System Fallback
            return """
                    {
                      "summary": "Phân rã bài toán phần mềm theo tiêu chuẩn Kiến trúc Microservices & Agile Scrum.",
                      "sourceReference": "PMBOK 7th Edition Agile Standards",
                      "sourceUrl": "https://www.atlassian.com/agile/project-management/work-breakdown-structure",
                      "tasks": [
                        {
                          "sprint": "Sprint 1",
                          "title": "Phân tích Yêu cầu Nghiệp vụ & Thiết kế Schema Cơ sở Dữ liệu",
                          "description": "Xây dựng biểu đồ ERD và viết DDL khởi tạo các bảng trong hệ thống.",
                          "priority": "URGENT",
                          "estimatedDays": 3,
                          "bufferDays": 1,
                          "assignedRole": "System Architect"
                        },
                        {
                          "sprint": "Sprint 1",
                          "title": "Triển khai Auth-Service & Phân Quyền Bảo Mật JWT RBAC",
                          "description": "Tạo API Đăng nhập, Đăng ký, Quên mật khẩu và cấp Token JWT an toàn.",
                          "priority": "HIGH",
                          "estimatedDays": 3,
                          "bufferDays": 0,
                          "assignedRole": "Backend Developer"
                        },
                        {
                          "sprint": "Sprint 2",
                          "title": "Xây dựng Giao diện Dashboard Quản Trị Trực Quan",
                          "description": "Thiết kế các biểu đồ thống kê chỉ số nghiệp vụ chính của hệ thống.",
                          "priority": "HIGH",
                          "estimatedDays": 4,
                          "bufferDays": 1,
                          "assignedRole": "Frontend Developer"
                        },
                        {
                          "sprint": "Sprint 2",
                          "title": "Tích hợp Cổng Thanh Toán Trực Tuyến VNPAY IPN Callback",
                          "description": "Xử lý tạo mã QR thanh toán và xác nhận giao dịch tự động.",
                          "priority": "HIGH",
                          "estimatedDays": 3,
                          "bufferDays": 0,
                          "assignedRole": "Backend Developer"
                        }
                      ]
                    }
                    """;
        }

        if (systemPrompt.contains("PM Agent")) {
            return """
                    ### 📊 BÁO CÁO TIẾN ĐỘ & RỦI RO SPACE

                    **1. Tóm tắt trạng thái:**
                    - Tỷ lệ hoàn thành công việc đang tiến triển tốt.
                    - Cần lưu ý các công việc có độ ưu tiên `HIGH` và `URGENT` chưa chuyển sang trạng thái `DONE`.

                    **2. Đánh giá rủi ro trễ deadline:**
                    - Khối lượng công việc tồn đọng tập trung ở giai đoạn phát triển Backend và Tích hợp AI.
                    - Rủi ro trễ hạn nếu các công việc `IN_PROGRESS` không hoàn thành đúng Sprint.

                    **3. Đề xuất hành động cho PM:**
                    - Ưu tiên giải quyết các công việc đang ở trạng thái `IN_PROGRESS`.
                    - Phân công thêm thành viên hỗ trợ cho các công việc có độ ưu tiên `URGENT`.
                    - Thường xuyên theo dõi bảng Kanban để cập nhật tiến độ tức thì.
                    """;
        } else if (systemPrompt.contains("Technical Advisor")) {
            return """
                    ### 💡 TƯ VẤN GIẢI PHÁP KỸ THUẬT & KIẾN TRÚC

                    **1. Nguyên nhân có thể xảy ra:**
                    - Xung đột cấu hình kết nối giữa các Microservices hoặc thiếu Header trong Yêu cầu HTTP.
                    - Chưa xử lý đúng Exception hoặc thiếu Timeout configuration.

                    **2. Hướng xử lý từng bước:**
                    - **Bước 1:** Kiểm tra log chi tiết từ Eureka Discovery Service và Spring Cloud OpenFeign.
                    - **Bước 2:** Đảm bảo Annotations `@EnableFeignClients` và `@RestControllerAdvice` đã được khai báo chính xác.
                    - **Bước 3:** Bổ sung xử lý `@ExceptionHandler` để phản hồi rõ ràng về phía Client.

                    **3. Gợi ý cấu hình / Code mẫu:**
                    ```java
                    // Ví dụ cấu hình Feign Client Retryer:
                    @Bean
                    public Retryer retryer() {
                        return new Retryer.Default(1000, 2000, 3);
                    }
                    ```
                    """;
        } else {
            return """
                    Xin chào! Tôi là AI Agent thuộc hệ thống PROGA.

                    Tôi đã nhận được yêu cầu của bạn:
                    > """ + userPrompt
                    + """

                            Hệ thống đã ghi nhận thông tin và sẵn sàng hỗ trợ bạn phân rã công việc, quản lý rủi ro và giải quyết các bài toán kỹ thuật!
                            """;
        }
    }

    private String buildSystemPrompt(AgentType agentType) {
        return switch (agentType) {
            case REQUIREMENT ->
                "Bạn là Requirement Agent (Business Analyst / PO) của PROGA. Hỗ trợ phân rã bài toán và làm rõ yêu cầu nghiệp vụ.";
            case PM ->
                "Bạn là PM Agent của PROGA. Hỗ trợ tóm tắt tiến độ, dự báo rủi ro deadline và tư vấn quản lý dự án.";
            case TECHNICAL_ADVISOR ->
                "Bạn là Technical Advisor Agent của PROGA. Tư vấn kiến trúc kỹ thuật, giải pháp phát triển và khắc phục bug.";
            case INFORMATION_SYNTHESIZER ->
                "Bạn là Information Synthesizer Agent của PROGA, chuyên trách thu thập và tổng hợp báo cáo tiến độ tuần trực quan, súc tích gồm công việc hoàn thành, vướng mắc kỹ thuật và kế hoạch tiếp theo của từng thành viên.";
        };
    }

    @Override
    @Transactional
    public void harvestKnowledge(KnowledgeHarvestRequest request) {
        log.info("Harvesting knowledge from Space: '{}' (spaceId={})", request.getTitle(), request.getSpaceId());
        AiKnowledgeSample sample = AiKnowledgeSample.builder()
                .spaceId(request.getSpaceId())
                .title(request.getTitle())
                .domain(request.getDomain() != null ? request.getDomain() : "Phát triển phần mềm Agile")
                .requirementText(request.getRequirementText())
                .summary(request.getSummary())
                .tasksJson(request.getTasksJson())
                .build();
        knowledgeSampleRepository.save(sample);

        // Also index Document into PgVector Store for vector semantic search if active
        if (vectorStoreService != null) {
            try {
                Map<String, Object> metadata = new HashMap<>();
                metadata.put("knowledge_id", sample.getId());
                metadata.put("title", sample.getTitle());
                metadata.put("domain", sample.getDomain());
                metadata.put("type", "HARVESTED_SPACE");
                org.springframework.ai.document.Document doc = new org.springframework.ai.document.Document(
                        sample.getTitle() + " - " + sample.getRequirementText(),
                        metadata);
                vectorStoreService.ingestDocuments(List.of(doc));
            } catch (Exception e) {
                log.warn("Could not ingest harvested space into Vector Store: {}", e.getMessage());
            }
        }
    }

    @Override
    @Transactional(readOnly = true)
    public List<AiKnowledgeSample> getHarvestedSamples() {
        return knowledgeSampleRepository.findAllByOrderByCreatedAtDesc();
    }

    private String asSafeString(Object val, String defaultVal) {
        if (val == null) return defaultVal;
        String s = val.toString().trim();
        return s.isEmpty() ? defaultVal : s;
    }

    private String asNullableString(Object val) {
        if (val == null) return null;
        String s = val.toString().trim();
        return (s.isEmpty() || "null".equalsIgnoreCase(s)) ? null : s;
    }

    private String normalizePriority(Object val) {
        if (val == null) return "MEDIUM";
        String p = val.toString().trim().toUpperCase();
        if (p.contains("URGENT")) return "URGENT";
        if (p.contains("HIGH")) return "HIGH";
        if (p.contains("LOW")) return "LOW";
        return "MEDIUM";
    }

    private int parseSafeInt(Object val, int defaultVal, int minVal) {
        if (val == null) return defaultVal;
        try {
            double d = (val instanceof Number n) ? n.doubleValue() : Double.parseDouble(val.toString().replaceAll("[^0-9.]", ""));
            return Math.max(minVal, (int) Math.round(d));
        } catch (Exception e) {
            return defaultVal;
        }
    }

    private String extractJson(String text) {
        if (text == null)
            return "{}";
        int start = text.indexOf("{");
        int end = text.lastIndexOf("}");
        if (start >= 0 && end > start) {
            return text.substring(start, end + 1);
        }
        return text;
    }

    private AiThreadResponse mapToThreadResponse(AiThread entity) {
        return AiThreadResponse.builder()
                .id(entity.getId())
                .openaiThreadId(entity.getOpenaiThreadId())
                .spaceId(entity.getSpaceId())
                .agentType(entity.getAgentType())
                .createdAt(entity.getCreatedAt())
                .build();
    }

    private AiChatMessageResponse mapToMessageResponse(AiChatMessage entity) {
        return AiChatMessageResponse.builder()
                .id(entity.getId())
                .threadId(entity.getThreadId())
                .senderType(entity.getSenderType())
                .messageContent(entity.getMessageContent())
                .jsonPayload(entity.getJsonPayload())
                .createdAt(entity.getCreatedAt())
                .build();
    }
}
