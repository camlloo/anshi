-- 「按时」V1：9 张表初始化（DEVELOPMENT.md §5）
-- 约定：时间一律 DATETIME（应用侧统一 Asia/Shanghai）；金额/剂量不做数值列（剂量只做展示文本）。

CREATE TABLE t_user (
    id            BIGINT AUTO_INCREMENT PRIMARY KEY,
    username      VARCHAR(32)  NOT NULL,
    phone         VARCHAR(20)  NULL COMMENT '长辈手机号登录（后续里程碑启用）',
    password_hash VARCHAR(100) NOT NULL,
    created_at    DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT uk_user_username UNIQUE (username),
    CONSTRAINT uk_user_phone UNIQUE (phone)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_unicode_ci COMMENT ='用户（监督者为主，长辈走配对码短令牌不建记录）';

CREATE TABLE t_elder (
    id            BIGINT AUTO_INCREMENT PRIMARY KEY,
    owner_user_id BIGINT      NOT NULL,
    name          VARCHAR(32) NOT NULL,
    birthday      DATE        NULL,
    meal_clock    JSON        NOT NULL COMMENT '饭点时钟，如 {"breakfast":"07:30","lunch":"12:00","dinner":"18:30"}',
    bedtime       TIME        NOT NULL DEFAULT '22:00:00',
    settings      JSON        NULL,
    created_at    DATETIME    NOT NULL DEFAULT CURRENT_TIMESTAMP,
    KEY idx_elder_owner (owner_user_id)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_unicode_ci COMMENT ='长辈档案';

CREATE TABLE t_family_member (
    id         BIGINT AUTO_INCREMENT PRIMARY KEY,
    elder_id   BIGINT      NOT NULL,
    user_id    BIGINT      NOT NULL,
    role       VARCHAR(16) NOT NULL COMMENT 'OWNER / GUARDIAN',
    created_at DATETIME    NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT uk_family_elder_user UNIQUE (elder_id, user_id)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_unicode_ci COMMENT ='一 elder 多监护人';

CREATE TABLE t_medication (
    id         BIGINT AUTO_INCREMENT PRIMARY KEY,
    elder_id   BIGINT       NOT NULL,
    name       VARCHAR(64)  NOT NULL,
    spec       VARCHAR(128) NULL COMMENT '规格文本，如 25mg×30片',
    image_url  VARCHAR(255) NULL,
    source     VARCHAR(16)  NOT NULL DEFAULT 'MANUAL' COMMENT 'MANUAL / SCAN（拍照建档）',
    status     VARCHAR(16)  NOT NULL DEFAULT 'ACTIVE' COMMENT 'ACTIVE / EXPIRED / STOPPED',
    created_at DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP,
    KEY idx_med_elder (elder_id)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_unicode_ci COMMENT ='药品实例';

CREATE TABLE t_dose_plan (
    id            BIGINT AUTO_INCREMENT PRIMARY KEY,
    medication_id BIGINT      NOT NULL,
    elder_id      BIGINT      NOT NULL,
    spec          JSON        NOT NULL COMMENT '给药方案 DSL，见 docs/PLAN-DSL.md',
    anchor_date   DATE        NOT NULL COMMENT '锚定日：EVERY_N_DAYS 按它差值取模，永不隐式重锚',
    end_date      DATE        NULL,
    version       INT         NOT NULL DEFAULT 1 COMMENT '改版 = 新 version，历史 dose 永不改动（I-2）',
    status        VARCHAR(16) NOT NULL DEFAULT 'ACTIVE' COMMENT 'ACTIVE / EXPIRED / CANCELLED',
    created_at    DATETIME    NOT NULL DEFAULT CURRENT_TIMESTAMP,
    KEY idx_plan_med (medication_id),
    KEY idx_plan_elder_status (elder_id, status)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_unicode_ci COMMENT ='给药方案';

CREATE TABLE t_dose_record (
    id               BIGINT AUTO_INCREMENT PRIMARY KEY,
    plan_id          BIGINT       NOT NULL,
    plan_version     INT          NOT NULL,
    elder_id         BIGINT       NOT NULL,
    planned_at       DATETIME     NOT NULL,
    dose_text        VARCHAR(128) NOT NULL COMMENT '展示文本快照（taper 分段每天可能不同）',
    miss_policy      VARCHAR(32)  NOT NULL COMMENT '物化时的漏服策略快照',
    status           VARCHAR(16)  NOT NULL DEFAULT 'PENDING' COMMENT 'PENDING / TAKEN / SKIPPED / MISSED / CANCELLED',
    escalation_stage TINYINT      NOT NULL DEFAULT 0 COMMENT '0 无 / 1 已再催(T+30min) / 2 已升级家人(T+2h)',
    taken_at         DATETIME     NULL,
    skip_reason      VARCHAR(32)  NULL,
    created_at       DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT uk_dose_plan_planned UNIQUE (plan_id, planned_at) COMMENT '幂等重生成的根（I-2）',
    KEY idx_dose_elder_time (elder_id, planned_at),
    KEY idx_dose_status_time (status, planned_at)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_unicode_ci COMMENT ='物化服药单：每一颗药都是一条记录';

CREATE TABLE t_dose_event (
    id          BIGINT AUTO_INCREMENT PRIMARY KEY,
    dose_id     BIGINT      NOT NULL,
    from_status VARCHAR(16) NULL,
    to_status   VARCHAR(16) NOT NULL,
    actor       VARCHAR(16) NOT NULL COMMENT 'ELDER / GUARDIAN / SCHEDULER / SYSTEM',
    detail      JSON        NULL,
    created_at  DATETIME    NOT NULL DEFAULT CURRENT_TIMESTAMP,
    KEY idx_event_dose (dose_id)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_unicode_ci COMMENT ='状态机审计流（I-2 一切留痕）';

CREATE TABLE t_notification (
    id            BIGINT AUTO_INCREMENT PRIMARY KEY,
    dedup_key     VARCHAR(128) NOT NULL COMMENT '投递幂等键：同一业务事件只发一次',
    elder_id      BIGINT       NOT NULL,
    channel       VARCHAR(16)  NOT NULL COMMENT 'INAPP / SMS(模拟)',
    template_code VARCHAR(64)  NOT NULL,
    biz_type      VARCHAR(32)  NOT NULL,
    biz_id        BIGINT       NULL,
    payload       JSON         NULL COMMENT '模板参数/收件人等',
    status        VARCHAR(16)  NOT NULL DEFAULT 'PENDING' COMMENT 'PENDING / SENT / FAILED / DEAD',
    retry_count   INT          NOT NULL DEFAULT 0,
    next_retry_at DATETIME     NULL,
    sent_at       DATETIME     NULL,
    created_at    DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT uk_notify_dedup UNIQUE (dedup_key),
    KEY idx_notify_retry (status, next_retry_at),
    KEY idx_notify_elder (elder_id)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_unicode_ci COMMENT ='通知投递流水（I-3 不丢不重）';

CREATE TABLE t_drug_rule (
    id         BIGINT AUTO_INCREMENT PRIMARY KEY,
    drug_a     VARCHAR(64)  NOT NULL,
    drug_b     VARCHAR(64)  NOT NULL COMMENT '应用侧把药名按字典序规范化为 (a,b) 再比对',
    severity   VARCHAR(16)  NOT NULL COMMENT 'WARN / DANGER',
    advice     VARCHAR(255) NOT NULL,
    created_at DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT uk_rule_pair UNIQUE (drug_a, drug_b)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_unicode_ci COMMENT ='手写交互/禁忌规则库（demo 数据，M3 灌 50 条）';
