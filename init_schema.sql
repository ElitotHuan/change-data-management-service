CREATE TABLE vietful_product
(
    product_id     int PRIMARY KEY,
    sku            text        NOT NULL UNIQUE,
    partner_sku    text,
    product_name   text,
    asset_type     text,
    has_serial     boolean,
    has_expiration boolean,
    color          text,
    size           text,
    description    text,
    is_active      boolean,
    units          text[],
    created_at     timestamptz NOT NULL,
    updated_at     timestamptz NOT NULL
);

-- Polling checkpoint (one row per polled source)
CREATE TABLE sync_checkpoint
(
    source          text PRIMARY KEY,
    watermark       timestamptz NOT NULL,
    last_run_at     timestamptz,
    last_success_at timestamptz,
    last_status     text,
    last_error      text,
    updated_at      timestamptz NOT NULL DEFAULT now()
);

CREATE TABLE product_head
(
    product_id        int PRIMARY KEY,
    version           integer          NOT NULL,
    content_hash      text COLLATE "C" NOT NULL,
    source_updated_at timestamptz      NOT NULL,
    updated_at        timestamptz      NOT NULL DEFAULT now()
);


CREATE TABLE product_change
(
    product_id        integer          NOT NULL,
    version           integer          NOT NULL,
    sku               text             NOT NULL,
    partner_sku       text,
    product_name      text,
    asset_type        text,
    has_serial        boolean,
    has_expiration    boolean,
    color             text,
    size              text,
    description       text,
    is_active         boolean,
    units             text[],
    source_created_at timestamptz,
    content_hash      text COLLATE "C" NOT NULL,
    source_updated_at timestamptz      NOT NULL,
    source            text             NOT NULL, -- POLL | EXCEL
    recorded_at       timestamptz      NOT NULL DEFAULT now(),
    PRIMARY KEY (product_id, version)
);