package com.proga.ai_service.dto;

import lombok.*;

import java.util.List;

@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class SynthesizedReportResponse {
    private long spaceId;
    private String spaceName;
    private Long sprintId;
    private String sprintName;
    private String generatedAt;
    private String summary; // Đánh giá chung ngắn gọn, súc tích

    // Số liệu KPI
    private int totalTasks;
    private int doneTasks;
    private int inReviewTasks;
    private int inProgressTasks;
    private int todoTasks;
    private int overdueTasks;
    private int completionRate; // Phần trăm hoàn thành 0-100

    // Phần 1: Công việc đã hoàn thành
    private List<CompletedTaskItem> completedTasks;

    // Phần 2: Vướng mắc kỹ thuật & Điệm nghẽn đang tồn đọng (Trích xuất từ bình luận & nhật ký)
    private List<TechnicalImpedimentItem> technicalImpediments;

    // Phần 3: Kế hoạch thực hiện tiếp theo của từng thành viên
    private List<MemberWorkloadPlanItem> memberPlans;

    // Đề xuất trọng tâm cho Quản lý dự án (PM)
    private List<String> pmRecommendations;

    // Raw markdown synthesis (nếu cần xem văn bản đầy đủ)
    private String markdownReport;

    @Getter
    @Setter
    @NoArgsConstructor
    @AllArgsConstructor
    @Builder
    public static class CompletedTaskItem {
        private String taskCode;
        private String title;
        private String assigneeName;
        private String completedDate;
        private String note;
    }

    @Getter
    @Setter
    @NoArgsConstructor
    @AllArgsConstructor
    @Builder
    public static class TechnicalImpedimentItem {
        private String taskCode;
        private String taskTitle;
        private String severity; // KHẨN CẤP, CAO, TRUNG BÌNH
        private String issueDescription; // Chi tiết vướng mắc kỹ thuật trích xuất từ thảo luận / log
        private String source; // Trích từ thảo luận task hoặc nhật ký trễ hạn
        private String suggestedFix; // Gợi ý xử lý
    }

    @Getter
    @Setter
    @NoArgsConstructor
    @AllArgsConstructor
    @Builder
    public static class MemberWorkloadPlanItem {
        private Long memberId;
        private String memberName;
        private String jobTitle;
        private int doneCount;
        private int inProgressCount;
        private String currentTask; // Công việc đang xử lý
        private String nextPlannedTask; // Công việc kế tiếp trong chu kỳ
        private String workloadStatus; // ỔN ĐỊNH, CAO, QUÁ TẢI, SẴN SÀNG NHẬN VIỆC
    }
}
