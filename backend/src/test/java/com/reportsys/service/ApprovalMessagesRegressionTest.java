package com.reportsys.service;

import com.reportsys.dao.*;
import com.reportsys.model.*;
import java.util.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.util.ReflectionTestUtils;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

class ApprovalMessagesRegressionTest {
    private final JdbcTemplate jdbc = mock(JdbcTemplate.class);
    private final ProcessLogService log = new ProcessLogService();

    @BeforeEach
    void fixture() {
        ReflectionTestUtils.setField(log, "jdbcTemplate", jdbc);
    }

    @ParameterizedTest
    @CsvSource({"DEPT_AUDIT,PASS,部门审核通过","TASK_AUDIT,PASS,任务方审核通过","INBOUND,PASS,数据已入库"})
    void outcomeNotifiesAssignedSubmitter(String node,String action,String title) {
        when(jdbc.queryForList(startsWith("SELECT fill_user_id"),eq(Long.class),eq(2L))).thenReturn(List.of(3L));
        log.log(1L,2L,node,"流程",action,4L,"");
        verify(jdbc).update(startsWith("INSERT INTO sys_message"),eq(3L),eq(title),anyString(),eq("TODO"),eq(1L),eq(2L));
    }

    @Test
    void correctionCreatesTodoForFillAssignee() {
        when(jdbc.queryForList(startsWith("SELECT DISTINCT user_id"),eq(Long.class),eq(1L))).thenReturn(List.of(3L));
        log.log(1L,null,"CORRECT","补正","CORRECT_START",4L,"");
        verify(jdbc).update(startsWith("INSERT INTO sys_message"),eq(3L),eq("补正通知"),anyString(),eq("TODO"),eq(1L),isNull());
    }

    @Test
    void submissionCreatesReviewerTodo() {
        when(jdbc.queryForList(contains("assign_type = 'AUDIT'"),eq(Long.class),eq(1L))).thenReturn(List.of(4L));
        log.log(1L,2L,"SUBMIT","提交","SUBMIT",3L,"");
        verify(jdbc).update(startsWith("INSERT INTO sys_message"),eq(4L),anyString(),anyString(),eq("TODO"),eq(1L),eq(2L));
    }

    @Test
    void reviewTodoReplacementClearsPreviousStageAndDeduplicatesRecipients() {
        when(jdbc.queryForList(contains("assign_type = 'AUDIT'"),eq(Long.class),eq(1L)))
                .thenReturn(List.of(3L,4L,4L));
        log.replaceReviewTodos(1L,2L,3L,true);
        var ordered = inOrder(jdbc);
        ordered.verify(jdbc).update(startsWith("DELETE FROM sys_message"),eq(1L),eq(2L),eq("待部门审核"),eq("待任务方审核"));
        ordered.verify(jdbc).update(startsWith("INSERT INTO sys_message"),eq(4L),eq("待任务方审核"),anyString(),eq("TODO"),eq(1L),eq(2L));
        verify(jdbc,times(1)).update(startsWith("INSERT INTO sys_message"),anyLong(),anyString(),anyString(),eq("TODO"),eq(1L),eq(2L));
    }

    @Test
    void rejectionStoresDecisionWithoutCreatingFillingData() {
        var applies = mock(RptDataApplyMapper.class);
        var data = mock(RptTaskDataMapper.class);
        var service = new RptDataApplyService();
        ReflectionTestUtils.setField(service,"rptDataApplyMapper",applies);
        ReflectionTestUtils.setField(service,"rptTaskDataMapper",data);
        var application = new RptDataApply();
        application.setStatus(0);
        application.setApplicantId(3L);
        when(applies.selectById(2L)).thenReturn(application);
        service.approve(2L,2,"退回修改",4L);
        assertThat(application.getStatus()).isEqualTo(2);
        assertThat(application.getAuditorId()).isEqualTo(4L);
        assertThat(application.getAuditComment()).isEqualTo("退回修改");
        verify(applies).updateById(application);
        verifyNoInteractions(data);
    }
}

