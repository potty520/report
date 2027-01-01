package com.reportsys.service;

import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.baomidou.mybatisplus.core.metadata.TableInfoHelper;
import com.reportsys.dao.*;
import com.reportsys.model.*;
import java.time.LocalDateTime;
import java.util.*;
import org.apache.ibatis.builder.MapperBuilderAssistant;
import org.junit.jupiter.api.*;
import org.mockito.ArgumentCaptor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.util.ReflectionTestUtils;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

class TaskLifecycleTest {
    private final RptTaskService service = new RptTaskService();
    private final RptTaskMapper tasks = mock(RptTaskMapper.class);
    private final RptTask task = new RptTask();

    @BeforeEach
    void setup() {
        TableInfoHelper.initTableInfo(new MapperBuilderAssistant(new MybatisConfiguration(),"task-test"),RptTask.class);
        ReflectionTestUtils.setField(service,"rptTaskMapper",tasks);
        when(tasks.selectById(8L)).thenReturn(task);
    }

    @Test
    void createStartsInDraftAndInheritsCycle() {
        var templates = mock(RptTemplateMapper.class);
        var template = new RptTemplate();
        template.setStatus(1);
        template.setFillingCycle(3);
        task.setTemplateId(1L);
        ReflectionTestUtils.setField(service,"rptTemplateMapper",templates);
        when(templates.selectById(1L)).thenReturn(template);
        service.createTask(task);
        assertThat(task.getStatus()).isZero();
        assertThat(task.getFillingCycle()).isEqualTo(3);
        verify(tasks).insert(task);
    }

    @Test
    void publishAndCloseUseConditionalUpdates() {
        when(tasks.update(isNull(),any())).thenReturn(1);
        service.publishTask(8L);
        service.closeTask(8L);
        var captor = ArgumentCaptor.forClass(LambdaUpdateWrapper.class);
        verify(tasks,times(2)).update(isNull(),captor.capture());
        var publish = captor.getAllValues().get(0);
        assertThat(publish.getSqlSegment()).contains("status =");
        assertThat(publish.getParamNameValuePairs().values()).contains(0,1,8L);
        var close = captor.getAllValues().get(1);
        assertThat(close.getSqlSegment()).contains("status IN");
        assertThat(close.getParamNameValuePairs().values()).contains(1,2,4,8L);
    }

    @Test
    void rejectedPublishRaisesStateError() {
        assertThatThrownBy(() -> service.publishTask(8L)).hasMessageContaining("只有草稿");
    }

    @Test
    void closedTaskRejectsAssignment() {
        task.setStatus(4);
        assertThatThrownBy(() -> service.assignTask(8L,List.of(2L),List.of())).hasMessageContaining("不能再分派");
    }

    private void saveDraft() {
        saveDraft(null, List.of());
    }

    private void saveDraft(String json, List<RptTemplateField> fields) {
        var fills = new RptTaskDataService();
        var auth = mock(AuthzService.class);
        when(auth.requireUserId()).thenReturn(2L);
        ReflectionTestUtils.setField(fills,"authz",auth);
        ReflectionTestUtils.setField(fills,"rptTaskMapper",tasks);
        ReflectionTestUtils.setField(fills,"rptTaskDataMapper",mock(RptTaskDataMapper.class));
        var materialize = mock(MaterializeService.class);
        when(materialize.fields(4L)).thenReturn(fields);
        task.setTemplateId(4L);
        ReflectionTestUtils.setField(fills,"materializeService",materialize);
        var data = new RptTaskData();
        data.setDataJson(json);
        data.setFillUserId(2L);
        data.setTaskId(8L);
        fills.fillData(data);
        assertThat(data.getStatus()).isZero();
    }

    @Test
    void saveRejectsWhitespaceKey() {
        task.setStatus(2);
        var key = new RptTemplateField();
        key.setFieldCode("item");
        key.setFieldName("项目");
        key.setIsKey(1);
        assertThatThrownBy(() -> saveDraft("[{\"item\":\"   \"}]", List.of(key)))
                .hasMessageContaining("第 1 行").hasMessageContaining("项目");
        saveDraft("[{\"item\":\"A001\"}]", List.of(key));
    }

    @Test
    void closedTaskRejectsDraft() {
        task.setStatus(4);
        assertThatThrownBy(this::saveDraft).hasMessageContaining("非填报中");
    }

    @Test
    void draftAcceptedBeforeDeadline() {
        task.setStatus(2);
        task.setFillDeadline(LocalDateTime.now().plusMinutes(1));
        saveDraft();
    }

    @Test
    void draftRejectedAfterDeadline() {
        task.setStatus(2);
        task.setFillDeadline(LocalDateTime.now().minusSeconds(1));
        assertThatThrownBy(this::saveDraft).hasMessageContaining("超过填报截止");
    }

    @Test
    void assignmentCountsFillAssignmentsAndDistinctSubmitters() {
        var jdbc = mock(JdbcTemplate.class);
        var stats = new ReportRankService();
        ReflectionTestUtils.setField(stats,"jdbc",jdbc);
        stats.assignStats(8L);
        var query = ArgumentCaptor.forClass(String.class);
        verify(jdbc).queryForList(query.capture(),eq(8L),eq(8L));
        assertThat(query.getValue()).contains("a.assign_type = 'FILL'","COUNT(DISTINCT d.fill_user_id)","d.status = 1","t.id = ?");
    }

    @Test
    void correctionStatsCountBatchesByTaskAndStatus() {
        var jdbc = mock(JdbcTemplate.class);
        var stats = new ReportRankService();
        ReflectionTestUtils.setField(stats,"jdbc",jdbc);
        String scope = " AND (? IS NULL OR task_id = ?)";
        String count = "SELECT COUNT(*) FROM rpt_correct_task WHERE ";
        when(jdbc.queryForObject(count+"(? IS NULL OR task_id = ?)",Long.class,8L,8L)).thenReturn(5L);
        when(jdbc.queryForObject(count+"status = 1"+scope,Long.class,8L,8L)).thenReturn(2L);
        when(jdbc.queryForObject(count+"status = 2"+scope,Long.class,8L,8L)).thenReturn(3L);
        assertThat(stats.correctStats(8L)).isEqualTo(Map.of("total",5L,"ongoing",2L,"finished",3L));
    }
}
