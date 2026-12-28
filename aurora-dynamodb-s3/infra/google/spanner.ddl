-- The table of the Spanner target: the shape of the Postgres row of a VersionedEntity<Order>, the
-- order as JSON. The searched paths are generated columns with the indexes of the Postgres migration,
-- as in MySQL. The workflow creates the database with this file, the test SpannerEmulatorTest too.
CREATE TABLE orders (
  id              STRING(36) NOT NULL,
  version         INT64      NOT NULL,
  created_at      TIMESTAMP  NOT NULL,
  last_updated_at TIMESTAMP  NOT NULL,
  payload         JSON       NOT NULL,
  user_id      STRING(MAX) AS (JSON_VALUE(payload, '$.userId')) STORED,
  order_type   STRING(MAX) AS (JSON_VALUE(payload, '$.orderType')) STORED,
  order_status STRING(MAX) AS (JSON_VALUE(payload, '$.orderStatus')) STORED,
  account_id   STRING(MAX) AS (JSON_VALUE(payload, '$.accountInfo.accountId')) STORED,
  address_id   STRING(MAX) AS (JSON_VALUE(payload, '$.shippingInfo.addressId')) STORED,
) PRIMARY KEY (id);
CREATE INDEX idx_orders_user_type ON orders (user_id, order_type);
CREATE INDEX idx_orders_status ON orders (order_status);
CREATE INDEX idx_orders_account ON orders (account_id);
CREATE INDEX idx_orders_address ON orders (address_id);
