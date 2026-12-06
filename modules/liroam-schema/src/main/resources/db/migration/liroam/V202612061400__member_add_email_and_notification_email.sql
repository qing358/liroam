-- 会员邮箱通行标识与通知邮件状态（流 1A）：
-- 1. 为 lr_notification 新增 email_status 列，记录交码二维码邮件与到期提醒邮件发送结果（NONE/SENT/FAILED）。
-- 2. 为壳表 li_member 新增 email 列与唯一索引 uk_li_member_email（纯自有迁移测试空库无 li_member 时自动跳过）。

ALTER TABLE lr_notification
    ADD COLUMN email_status VARCHAR(16) NOT NULL DEFAULT 'NONE' COMMENT '邮件状态 NONE/SENT/FAILED' AFTER sms_status;

SET @liroam_has_member := (
    SELECT COUNT(*)
      FROM information_schema.tables
     WHERE table_schema = DATABASE() AND table_name = 'li_member'
);

SET @liroam_has_member_email := (
    SELECT COUNT(*)
      FROM information_schema.columns
     WHERE table_schema = DATABASE() AND table_name = 'li_member' AND column_name = 'email'
);

SET @liroam_add_member_email_sql := IF(
    @liroam_has_member > 0 AND @liroam_has_member_email = 0,
    'ALTER TABLE li_member ADD COLUMN email VARCHAR(128) NULL DEFAULT NULL COMMENT ''电子邮箱''',
    'DO 0'
);
PREPARE liroam_add_member_email FROM @liroam_add_member_email_sql;
EXECUTE liroam_add_member_email;
DEALLOCATE PREPARE liroam_add_member_email;

SET @liroam_has_member_email_idx := (
    SELECT COUNT(*)
      FROM information_schema.statistics
     WHERE table_schema = DATABASE() AND table_name = 'li_member' AND index_name = 'uk_li_member_email'
);

SET @liroam_add_member_email_idx_sql := IF(
    @liroam_has_member > 0 AND @liroam_has_member_email_idx = 0,
    'ALTER TABLE li_member ADD UNIQUE INDEX uk_li_member_email (email)',
    'DO 0'
);
PREPARE liroam_add_member_email_idx FROM @liroam_add_member_email_idx_sql;
EXECUTE liroam_add_member_email_idx;
DEALLOCATE PREPARE liroam_add_member_email_idx;
