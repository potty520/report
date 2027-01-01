package com.reportsys.service;

import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.metadata.TableInfoHelper;
import com.reportsys.dao.*;
import com.reportsys.model.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicBoolean;
import org.apache.ibatis.builder.MapperBuilderAssistant;
import org.junit.jupiter.api.*;
import org.springframework.test.util.ReflectionTestUtils;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

class ConcurrentWorkflowRegressionTest {
    private final RptTaskDataMapper rows = mock(RptTaskDataMapper.class);
    private final RptTaskAssignMapper assignments = mock(RptTaskAssignMapper.class);
    private final ProcessLogService log = mock(ProcessLogService.class);
    private final RptTaskDataService service = new RptTaskDataService();
    private final RptTaskData row = new RptTaskData();

    @BeforeEach
    void fixture() {
        var metadata = new MapperBuilderAssistant(new MybatisConfiguration(), "workflow-test");
        TableInfoHelper.initTableInfo(metadata,RptTaskData.class);
        TableInfoHelper.initTableInfo(metadata,RptTaskAssign.class);
        var auth = mock(AuthzService.class);
        when(auth.requireUserId()).thenReturn(2L);
        ReflectionTestUtils.setField(service,"authz",auth);
        ReflectionTestUtils.setField(service,"rptTaskDataMapper",rows);
        ReflectionTestUtils.setField(service,"rptTaskAssignMapper",assignments);
        ReflectionTestUtils.setField(service,"processLog",log);
        ReflectionTestUtils.setField(service,"qualityReportService",mock(QualityReportService.class));
        var tasks = mock(RptTaskMapper.class);
        ReflectionTestUtils.setField(service,"rptTaskMapper",tasks);
        when(tasks.selectById(1L)).thenReturn(new RptTask());
        row.setTaskId(1L);
        row.setFillUserId(2L);
        row.setStatus(0);
        row.setDataJson("[{}]");
        when(rows.selectById(3L)).thenReturn(row);
    }

    // Simulate the mapper's atomic affected-row contract after both readers reach the update.
    private void race(Runnable first, Runnable second, String conflict) throws Exception {
        var barrier = new CyclicBarrier(2);
        var claimed = new AtomicBoolean();
        when(rows.update(isNull(),any())).thenAnswer(call -> {
            barrier.await(5,TimeUnit.SECONDS);
            return claimed.compareAndSet(false,true) ? 1 : 0;
        });
        var pool = Executors.newFixedThreadPool(2);
        try {
            var left = pool.submit(() -> outcome(first));
            var right = pool.submit(() -> outcome(second));
            assertThat(List.of(left.get(8,TimeUnit.SECONDS),right.get(8,TimeUnit.SECONDS)))
                    .anyMatch("success"::equals).anyMatch(message -> message.contains(conflict));
        } finally {
            pool.shutdownNow();
        }
    }

    private String outcome(Runnable operation) {
        try {
            operation.run();
            return "success";
        } catch (RuntimeException error) {
            return error.getMessage();
        }
    }

    @Test
    void simultaneousSubmitHasOneWinner() throws Exception {
        race(() -> service.submitData(3L), () -> service.submitData(3L), "状态已变更");
        verify(assignments).update(isNull(),any());
    }

    @Test
    void simultaneousDepartmentApprovalHasOneWinner() throws Exception {
        row.setStatus(1);
        race(() -> service.deptAudit(3L,true,"",5L),
                () -> service.deptAudit(3L,true,"",6L), "状态已变更");
        verify(log).log(eq(1L),eq(3L),eq("DEPT_AUDIT"),anyString(),eq("PASS"),anyLong(),eq(""));
    }

    @Test
    void simultaneousFinalApprovalHasOneWinner() throws Exception {
        row.setStatus(1);
        row.setDeptAuditStatus(1);
        race(() -> service.taskAudit(3L,true,"",5L),
                () -> service.taskAudit(3L,true,"",6L), "状态已变更");
        verify(log).log(eq(1L),eq(3L),eq("TASK_AUDIT"),anyString(),eq("PASS"),anyLong(),eq(""));
    }

    @Test
    void repeatSubmitDoesNotUpdateAssignment() {
        row.setStatus(1);
        assertThatThrownBy(() -> service.submitData(3L)).hasMessageContaining("重复提交");
        verifyNoInteractions(assignments,log);
    }

    @Test
    void draftRejectsPrematureDepartmentDecision() {
        assertThatThrownBy(() -> service.deptAudit(3L,false,"",5L)).hasMessageContaining("未提交");
        verify(rows,never()).update(isNull(),any());
    }

    @Test
    void deadlineBoundaryIsInclusive() {
        var task = new RptTask();
        var deadline = java.time.LocalDateTime.of(2026, 1, 1, 12, 0);
        task.setFillDeadline(deadline);
        assertThatCode(() -> RptTaskDataService.assertSubmissionDeadline(task, deadline)).doesNotThrowAnyException();
        assertThatThrownBy(() -> RptTaskDataService.assertSubmissionDeadline(task, deadline.plusNanos(1)))
                .hasMessageContaining("截止");
    }

    @Test
    void submissionChecksCurrentDeadline() {
        var tasks = mock(RptTaskMapper.class);
        var task = new RptTask();
        task.setStatus(2);
        task.setFillDeadline(java.time.LocalDateTime.now().minusMinutes(1));
        when(tasks.selectById(1L)).thenReturn(task);
        ReflectionTestUtils.setField(service,"rptTaskMapper",tasks);
        when(rows.update(isNull(),any())).thenReturn(1);
        assertThatThrownBy(() -> service.submitData(3L)).hasMessageContaining("截止");
        verify(rows,never()).update(isNull(),any());
    }
}

