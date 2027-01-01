package com.reportsys.service;

import com.reportsys.dao.*;
import com.reportsys.model.*;
import java.io.ByteArrayInputStream;
import java.util.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.util.ReflectionTestUtils;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

class ImportFailureRegressionTest {
    @Test
    void invalidWorkbookRejected() {
        var stream = new ByteArrayInputStream(new byte[]{1,2,3,4});
        assertThatThrownBy(() -> new ExcelService().parseHeader(stream,0)).isInstanceOf(RuntimeException.class);
    }

    @Test
    void invalidWorkbookRowsRejected() {
        var stream = new ByteArrayInputStream(new byte[]{1,2,3,4});
        assertThatThrownBy(() -> new ExcelService().parseRows(stream,0)).isInstanceOf(RuntimeException.class);
    }

    @Test
    void missingHeaderYieldsNoRows() {
        var excel = new ExcelService();
        var bytes = excel.buildTemplate(List.of("金额"),null);
        assertThat(excel.parseRows(new ByteArrayInputStream(bytes),10)).isEmpty();
    }

    @ParameterizedTest
    @ValueSource(strings={"order", "line item", "table"})
    void unusualColumnNamesAreQuoted(String name) {
        var field = new RptTemplateField();
        field.setFieldCode(name);
        field.setFieldType("VARCHAR");
        assertThat(DialectSupport.createTable(DialectSupport.Dialect.MYSQL,"target","items",List.of(field)))
                .contains("`" + name + "` VARCHAR");
    }

    @Test
    void invalidMiddleRowIsReported() {
        var jdbc = mock(JdbcTemplate.class);
        when(jdbc.queryForList(anyString(),eq(1L))).thenReturn(List.of(
                Map.of("fieldName","金额","fieldCode","amount","fieldType","DECIMAL")));
        var service = new ImportVerifyService();
        ReflectionTestUtils.setField(service,"jdbc",jdbc);
        var result = service.verify(1L,List.of(Map.of("amount","1"),Map.of("amount","bad"),Map.of("amount","3")),2L);
        assertThat(result).containsEntry("passed",false);
        assertThat(result.get("stage1").toString()).contains("row=2","金额");
    }

    @Test
    void largeWorkbookPreservesRows() {
        var excel = new ExcelService();
        List<Map<String,Object>> rows = new ArrayList<>();
        for (int i = 0; i < 20000; i++) rows.add(Map.of("编号",i));
        byte[] bytes = excel.export(List.of("编号"),rows);
        var parsed = excel.parseRows(new ByteArrayInputStream(bytes),0);
        assertThat(parsed).hasSize(20000);
        assertThat(parsed.get(19999)).containsEntry("编号","19999");
    }
}

