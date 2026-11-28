-- 底座功能开关（集成方案 §4、全量开发计划 §4 K1）：一个开关表管三端入口；菜单停放可逆，不删上游数据。只增表。

CREATE TABLE lr_shell_feature (
    id          BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
    feature_key VARCHAR(64)     NOT NULL,
    title       VARCHAR(64)     NOT NULL,
    enabled     TINYINT(1)      NOT NULL COMMENT '种子只在首次插入时给值，之后以后台为准',
    note        VARCHAR(255)    NULL COMMENT '为什么关、打开前要做什么',
    sort_order  INT             NOT NULL DEFAULT 0,
    created_at  DATETIME(3)     NOT NULL DEFAULT (UTC_TIMESTAMP(3)),
    updated_at  DATETIME(3)     NOT NULL DEFAULT (UTC_TIMESTAMP(3)),
    PRIMARY KEY (id),
    UNIQUE KEY uk_shell_feature_key (feature_key)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_general_ci COMMENT = '底座功能开关';

CREATE TABLE lr_shell_feature_binding (
    id          BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
    feature_key VARCHAR(64)     NOT NULL,
    kind        VARCHAR(16)     NOT NULL COMMENT 'MANAGER_MENU（li_menu.id）/ STORE_MENU（li_store_menu.id）/ BUYER_ROUTE（老买家端路由名）/ BUYER_API（buyer-api 路径前缀）',
    ref         VARCHAR(255)    NOT NULL,
    created_at  DATETIME(3)     NOT NULL DEFAULT (UTC_TIMESTAMP(3)),
    PRIMARY KEY (id),
    UNIQUE KEY uk_shell_feature_binding_ref (kind, ref),
    KEY idx_shell_feature_binding_feature (feature_key)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_general_ci COMMENT = '功能开关管到的入口（由 R__liroam_shell_features 按文件覆盖）';

CREATE TABLE lr_menu_parking (
    id          BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
    kind        VARCHAR(16)     NOT NULL COMMENT 'MANAGER_MENU（li_menu）/ STORE_MENU（li_store_menu）',
    menu_id     VARCHAR(64)     NOT NULL,
    row_json    JSON            NOT NULL COMMENT '停放时的整行原值，移回时按列写回',
    created_at  DATETIME(3)     NOT NULL DEFAULT (UTC_TIMESTAMP(3)),
    PRIMARY KEY (id),
    UNIQUE KEY uk_menu_parking (kind, menu_id)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_general_ci COMMENT = '功能关闭时从壳菜单表移出的行';
