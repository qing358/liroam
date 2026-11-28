-- 旅行卡上架向导（K5）：一次提交一个请求键，重复提交（双击、超时重试）返回同一个壳商品，不建第二个。
CREATE TABLE lr_listing_request (
    id          BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
    request_key VARCHAR(64)     NOT NULL COMMENT '向导打开时由前端生成，一次上架一个',
    li_goods_id VARCHAR(64)     NULL COMMENT '建成的壳商品；与本行同一事务写入',
    created_by  VARCHAR(64)     NOT NULL,
    created_at  DATETIME(3)     NOT NULL DEFAULT (UTC_TIMESTAMP(3)),
    PRIMARY KEY (id),
    UNIQUE KEY uk_listing_request_key (request_key)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_general_ci COMMENT = '上架向导请求（幂等）';
