-- 在当前填报系统数据库执行，支持 MySQL 5.7 和 8.0。
SET @report_field_scale_ddl = IF(
    EXISTS (
        SELECT 1
        FROM information_schema.columns
        WHERE table_schema = DATABASE()
          AND table_name = 'rpt_template_field'
          AND column_name = 'field_scale'
    ),
    'SELECT 1',
    'ALTER TABLE rpt_template_field ADD COLUMN field_scale INT DEFAULT NULL AFTER field_length'
);
PREPARE report_field_scale_stmt FROM @report_field_scale_ddl;
EXECUTE report_field_scale_stmt;
DEALLOCATE PREPARE report_field_scale_stmt;
