package com.reportsys.service;

import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.baomidou.mybatisplus.core.metadata.TableInfoHelper;
import com.reportsys.dao.*;
import com.reportsys.model.*;
import org.apache.ibatis.builder.MapperBuilderAssistant;
import org.junit.jupiter.api.*;
import org.mockito.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.test.util.ReflectionTestUtils;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

class AuditRulesTest {
    private final RptTaskDataMapper rows = mock(RptTaskDataMapper.class);
    private final RptTaskDataService service = new RptTaskDataService();
    private final RptTaskData row = new RptTaskData();

    @BeforeEach
    void setup() {
        TableInfoHelper.initTableInfo(new MapperBuilderAssistant(new MybatisConfiguration(), "audit-test"), RptTaskData.class);
        ReflectionTestUtils.setField(service, "rptTaskDataMapper", rows);
        ReflectionTestUtils.setField(service, "qualityReportService", mock(QualityReportService.class));
        ReflectionTestUtils.setField(service, "processLog", mock(ProcessLogService.class));
        ReflectionTestUtils.setField(service, "authz", new AuthzService());
        row.setTaskId(5L);
        row.setFillUserId(2L);
        row.setStatus(1);
        when(rows.selectById(3L)).thenReturn(row);
    }

    @Test
    void departmentCannotReviewOwnSubmission() {
        assertThatThrownBy(() -> service.deptAudit(3L,true,"",2L))
                .isInstanceOf(AccessDeniedException.class).hasMessageContaining("自己");
    }

    @Test
    void taskOwnerCannotReviewOwnSubmission() {
        row.setDeptAuditStatus(1);
        assertThatThrownBy(() -> service.taskAudit(3L,true,"",2L))
                .isInstanceOf(AccessDeniedException.class).hasMessageContaining("自己");
    }

    @Test
    void pendingDepartmentReviewBlocksTaskReview() {
        row.setDeptAuditStatus(0);
        assertThatThrownBy(() -> service.taskAudit(3L,true,"",7L)).hasMessageContaining("部门审核未通过");
    }

    @Test
    void departmentRejectionBlocksTaskReview() {
        row.setDeptAuditStatus(2);
        assertThatThrownBy(() -> service.taskAudit(3L,true,"",7L)).hasMessageContaining("部门审核未通过");
    }

    @Test
    void draftCannotBeReviewed() {
        row.setStatus(0);
        assertThatThrownBy(() -> service.deptAudit(3L,true,"",7L)).hasMessageContaining("未提交");
    }

    @Test
    void rejectionRestoresDraftAndClearsSubmissionTime() {
        ReflectionTestUtils.setField(service, "authz", mock(AuthzService.class));
        when(rows.update(isNull(),any())).thenReturn(1);
        service.deptAudit(3L,false,"补交",7L);
        var updates = ArgumentCaptor.forClass(LambdaUpdateWrapper.class);
        verify(rows,times(2)).update(isNull(),updates.capture());
        var rollback = updates.getAllValues().get(1);
        assertThat(rollback.getSqlSet()).contains("status=", "submit_time=", "audit_status=");
        assertThat(rollback.getParamNameValuePairs().values()).contains(0, null, 2);
    }

    @Test
    void correctionStartsOneBatchPerRequest() {
        var tasks = mock(RptTaskMapper.class);
        var jdbc = mock(JdbcTemplate.class);
        ReflectionTestUtils.setField(service,"rptTaskMapper",tasks);
        ReflectionTestUtils.setField(service,"jdbcTemplate",jdbc);
        when(tasks.selectById(5L)).thenReturn(new RptTask());
        when(jdbc.queryForObject("SELECT LAST_INSERT_ID()",Long.class)).thenReturn(11L,12L);
        assertThat(service.startCorrect(5L,"3","补正",7L)).isEqualTo(11L);
        assertThat(service.startCorrect(5L,"3","补正",7L)).isEqualTo(12L);
        verify(jdbc,times(2)).update(startsWith("INSERT INTO rpt_correct_task "),eq(5L),eq("3"),eq(7L),eq("补正"));
    }

    @Test
    void applicantCannotApproveOwnApplication() {
        var applications = mock(RptDataApplyMapper.class);
        var approval = new RptDataApplyService();
        ReflectionTestUtils.setField(approval,"rptDataApplyMapper",applications);
        var application = new RptDataApply();
        application.setApplicantId(2L);
        application.setStatus(0);
        when(applications.selectById(4L)).thenReturn(application);
        assertThatThrownBy(() -> approval.approve(4L,1,"",2L))
                .isInstanceOf(AccessDeniedException.class).hasMessageContaining("自己");
    }
}
