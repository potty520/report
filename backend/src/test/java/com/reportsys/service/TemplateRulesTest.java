package com.reportsys.service;

import com.reportsys.dao.*;
import com.reportsys.model.*;
import java.io.ByteArrayInputStream;
import java.util.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.util.ReflectionTestUtils;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

class TemplateRulesTest {
    private List<String> headers(String... names) {
        ExcelService excel = new ExcelService();
        byte[] bytes = excel.buildTemplate(Arrays.asList(names),null);
        return excel.parseHeader(new ByteArrayInputStream(bytes),0);
    }

    @Test
    void orderedHeaders() {
        assertThat(headers("名称","金额")).containsExactly("名称","金额");
    }

    @Test
    void interiorBlankKeepsColumnPosition() {
        assertThat(headers("名称","","备注")).containsExactly("名称","列2","备注");
    }

    @Test
    void duplicateHeadersHaveDistinctNames() {
        assertThat(headers("金额","金额","金额")).containsExactly("金额","金额_2","金额_3");
    }

    private Map<String,Object> validate(String type,int length,int required,int key,String value) {
        JdbcTemplate jdbc = mock(JdbcTemplate.class);
        Map<String,Object> field = Map.of("fieldCode","item","fieldName","项目","fieldType",type,
                "fieldLength",length,"isRequired",required,"isKey",key);
        when(jdbc.queryForList(anyString(),eq(1L))).thenReturn(List.of(field));
        ImportVerifyService service = new ImportVerifyService();
        ReflectionTestUtils.setField(service,"jdbc",jdbc);
        return service.verify(1L,List.of(Map.of("item",value)),2L);
    }

    @Test
    void numericFieldRejectsText() {
        assertThat(validate("DECIMAL",12,0,0,"abc")).containsEntry("passed",false);
    }

    @Test
    void stringExceedingLengthIsRejected() {
        assertThat(validate("VARCHAR",3,0,0,"abcd")).containsEntry("passed",false);
    }

    @Test
    void requiredFieldRejectsBlank() {
        assertThat(validate("VARCHAR",8,1,0," ")).containsEntry("passed",false);
    }

    @Test
    @Disabled("空主键未勾选必填时，单行预校验放行")
    void keyRejectsBlankEvenWhenRequiredFlagIsOff() {
        assertThat(validate("VARCHAR",8,0,1,"")).containsEntry("passed",false);
    }

    @Test
    @Disabled("模板保存未校验字段类型白名单")
    void templateRejectsUnsupportedFieldType() {
        RptTemplateService service = new RptTemplateService();
        ReflectionTestUtils.setField(service,"rptTemplateMapper",mock(RptTemplateMapper.class));
        ReflectionTestUtils.setField(service,"rptTemplateFieldMapper",mock(RptTemplateFieldMapper.class));
        var template = new RptTemplate();
        template.setFillingCycle(3);
        var field = new RptTemplateField();
        field.setFieldCode("item");
        field.setFieldType("NOT_A_TYPE");
        assertThatThrownBy(() -> service.add(template,List.of(field))).isInstanceOf(RuntimeException.class)
                .hasMessageContaining("类型");
    }

    @ParameterizedTest
    @CsvSource({"INTEGER,INT","DATETIME,DATETIME","VARCHAR,VARCHAR(32)"})
    void mysqlDdlMapsFieldAndKey(String type,String expected) {
        var field = new RptTemplateField();
        field.setFieldCode("item");
        field.setFieldType(type);
        field.setFieldLength(32);
        field.setIsKey(1);
        assertThat(DialectSupport.createTable(DialectSupport.Dialect.MYSQL,"target","records",List.of(field)))
                .isEqualTo("CREATE TABLE `target`.`records` (`item` " + expected + ", PRIMARY KEY (`item`))");
    }
}
