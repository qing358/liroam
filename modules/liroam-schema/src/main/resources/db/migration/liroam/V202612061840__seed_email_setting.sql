-- 补齐系统邮箱配置（li_setting.EMAIL_SETTING）初始行：默认 smtp.qq.com:465 SSL（发件人「轻游 Liroam」）。
-- 若库里已存在 EMAIL_SETTING 或测试库无 li_setting 表则幂等跳过；发件邮箱与授权码由后台「设置 › 系统设置 › 邮箱配置」或环境变量 LIROAM_MAIL_* 提供。

SET @liroam_has_setting := (SELECT COUNT(*) FROM information_schema.tables WHERE table_schema = DATABASE() AND table_name = 'li_setting');
SET @liroam_seed_email_sql := IF(@liroam_has_setting > 0,
    'INSERT IGNORE INTO li_setting (id, create_by, create_time, delete_flag, setting_value)
     VALUES (''EMAIL_SETTING'', ''admin'', NOW(), b''0'', ''{"host":"smtp.qq.com","port":465,"username":"","password":"","fromName":"轻游 Liroam","sslEnable":true,"isTestModel":false}'')',
    'DO 0');
PREPARE liroam_seed_email_stmt FROM @liroam_seed_email_sql;
EXECUTE liroam_seed_email_stmt;
DEALLOCATE PREPARE liroam_seed_email_stmt;
