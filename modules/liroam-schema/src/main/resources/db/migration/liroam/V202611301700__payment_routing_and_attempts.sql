-- 支付通道配置、终端×支付方式路由矩阵、支付尝试单与原路退款尝试单

CREATE TABLE lr_payment_channel_config (
    id              BIGINT UNSIGNED NOT NULL AUTO_INCREMENT PRIMARY KEY,
    channel_code    VARCHAR(32)     NOT NULL,
    display_name    VARCHAR(64)     NOT NULL,
    enabled         TINYINT(1)      NOT NULL DEFAULT 0,
    config_json     JSON            NULL,
    secret_cipher   VARBINARY(16384) NULL,
    key_version     INT             NULL,
    last_probe_ok   TINYINT(1)      NULL,
    last_probe_msg  VARCHAR(255)    NULL,
    last_probe_at   DATETIME(3)     NULL,
    updated_by      VARCHAR(64)     NULL,
    created_at      DATETIME(3)     NOT NULL DEFAULT (UTC_TIMESTAMP(3)),
    updated_at      DATETIME(3)     NOT NULL DEFAULT (UTC_TIMESTAMP(3)),
    UNIQUE KEY uk_pay_channel_code (channel_code)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_unicode_ci;

CREATE TABLE lr_payment_route (
    id              BIGINT UNSIGNED NOT NULL AUTO_INCREMENT PRIMARY KEY,
    terminal        VARCHAR(32)     NOT NULL,
    payment_method  VARCHAR(32)     NOT NULL,
    channel_code    VARCHAR(32)     NOT NULL,
    enabled         TINYINT(1)      NOT NULL DEFAULT 1,
    sort_order      INT             NOT NULL DEFAULT 10,
    updated_by      VARCHAR(64)     NULL,
    created_at      DATETIME(3)     NOT NULL DEFAULT (UTC_TIMESTAMP(3)),
    updated_at      DATETIME(3)     NOT NULL DEFAULT (UTC_TIMESTAMP(3)),
    UNIQUE KEY uk_pay_route_terminal_method (terminal, payment_method)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_unicode_ci;

CREATE TABLE lr_payment_attempt (
    id                      BIGINT UNSIGNED NOT NULL AUTO_INCREMENT PRIMARY KEY,
    attempt_no              VARCHAR(32)     NOT NULL,
    order_type              VARCHAR(16)     NOT NULL,
    sn                      VARCHAR(64)     NOT NULL,
    li_order_sn             VARCHAR(64)     NULL,
    order_sns_json          JSON            NOT NULL,
    member_id               VARCHAR(64)     NULL,
    terminal                VARCHAR(32)     NOT NULL,
    payment_method          VARCHAR(32)     NOT NULL,
    channel_code            VARCHAR(32)     NOT NULL,
    merchant_no             VARCHAR(64)     NULL,
    term_no                 VARCHAR(32)     NULL,
    sub_appid               VARCHAR(64)     NULL,
    launch_mode             VARCHAR(32)     NULL,
    action_type             VARCHAR(32)     NULL,
    launch_payload_json     JSON            NULL,
    amount_fen              BIGINT          NOT NULL,
    status                  VARCHAR(32)     NOT NULL DEFAULT 'CREATED',
    channel_trade_no        VARCHAR(64)     NULL,
    channel_log_no          VARCHAR(32)     NULL,
    acc_trade_no            VARCHAR(64)     NULL,
    counter_order_no        VARCHAR(64)     NULL,
    is_settled_order_winner TINYINT(1)      NOT NULL DEFAULT 0,
    last_queried_at         DATETIME(3)     NULL,
    paid_at                 DATETIME(3)     NULL,
    expire_at               DATETIME(3)     NULL,
    closed_at               DATETIME(3)     NULL,
    fail_reason             VARCHAR(255)    NULL,
    created_at              DATETIME(3)     NOT NULL DEFAULT (UTC_TIMESTAMP(3)),
    updated_at              DATETIME(3)     NOT NULL DEFAULT (UTC_TIMESTAMP(3)),
    UNIQUE KEY uk_pay_attempt_no (attempt_no),
    KEY idx_pay_attempt_sn (order_type, sn),
    KEY idx_pay_attempt_li_order (li_order_sn),
    KEY idx_pay_attempt_log_no (channel_code, channel_log_no),
    KEY idx_pay_attempt_trade_no (channel_code, channel_trade_no),
    KEY idx_pay_attempt_status_created (status, created_at)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_unicode_ci;

CREATE TABLE lr_payment_refund_attempt (
    id                    BIGINT UNSIGNED NOT NULL AUTO_INCREMENT PRIMARY KEY,
    refund_attempt_no     VARCHAR(32)     NOT NULL,
    payment_attempt_id    BIGINT UNSIGNED NOT NULL,
    li_order_sn           VARCHAR(64)     NOT NULL,
    refund_case_id        BIGINT UNSIGNED NULL,
    after_sale_no         VARCHAR(64)     NULL,
    channel_code          VARCHAR(32)     NOT NULL,
    merchant_no           VARCHAR(64)     NULL,
    term_no               VARCHAR(32)     NULL,
    origin_attempt_no     VARCHAR(32)     NOT NULL,
    origin_trade_no       VARCHAR(64)     NULL,
    origin_log_no         VARCHAR(32)     NULL,
    refund_fen            BIGINT          NOT NULL,
    status                VARCHAR(32)     NOT NULL DEFAULT 'PENDING',
    channel_refund_no     VARCHAR(64)     NULL,
    channel_refund_log_no VARCHAR(32)     NULL,
    reason                VARCHAR(255)    NULL,
    error_msg             VARCHAR(255)    NULL,
    refunded_at           DATETIME(3)     NULL,
    created_at            DATETIME(3)     NOT NULL DEFAULT (UTC_TIMESTAMP(3)),
    updated_at            DATETIME(3)     NOT NULL DEFAULT (UTC_TIMESTAMP(3)),
    UNIQUE KEY uk_pay_refund_attempt_no (refund_attempt_no),
    KEY idx_pay_refund_order (li_order_sn),
    KEY idx_pay_refund_case (refund_case_id)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_unicode_ci;

-- 内置基础支付通道配置行（外部聚合收单通道由对应适配器模块幂等注册）
INSERT INTO lr_payment_channel_config (channel_code, display_name, enabled) VALUES
    ('WECHAT_DIRECT', '微信官方直连', 1),
    ('ALIPAY_DIRECT', '支付宝官方直连', 1),
    ('WALLET', '平台预存款余额', 1),
    ('MOCK', '本地模拟收单桩', 0)
ON DUPLICATE KEY UPDATE display_name = VALUES(display_name);

-- 初始终端 × 支付方式默认直连路由矩阵（WECHAT_MP 严禁启用 ALIPAY / UNIONPAY）
INSERT INTO lr_payment_route (terminal, payment_method, channel_code, enabled, sort_order) VALUES
    ('PC', 'WECHAT', 'WECHAT_DIRECT', 1, 10),
    ('PC', 'ALIPAY', 'ALIPAY_DIRECT', 1, 20),
    ('PC', 'UNIONPAY', 'WECHAT_DIRECT', 0, 30),
    ('PC', 'WALLET', 'WALLET', 1, 40),
    ('H5', 'WECHAT', 'WECHAT_DIRECT', 1, 10),
    ('H5', 'ALIPAY', 'ALIPAY_DIRECT', 1, 20),
    ('H5', 'UNIONPAY', 'WECHAT_DIRECT', 0, 30),
    ('H5', 'WALLET', 'WALLET', 1, 40),
    ('WECHAT_H5', 'WECHAT', 'WECHAT_DIRECT', 1, 10),
    ('WECHAT_H5', 'ALIPAY', 'ALIPAY_DIRECT', 1, 20),
    ('WECHAT_H5', 'UNIONPAY', 'WECHAT_DIRECT', 0, 30),
    ('WECHAT_H5', 'WALLET', 'WALLET', 1, 40),
    ('WECHAT_MP', 'WECHAT', 'WECHAT_DIRECT', 1, 10),
    ('WECHAT_MP', 'WALLET', 'WALLET', 1, 40)
ON DUPLICATE KEY UPDATE sort_order = VALUES(sort_order);
