CREATE TABLE confirmation_token (
  id BIGINT AUTO_INCREMENT PRIMARY KEY,
  pending_registration_id BIGINT NOT NULL,
  token_hash CHAR(64) NOT NULL,
  created_at DATETIME(6) NOT NULL,
  expires_at DATETIME(6) NOT NULL,
  used_at DATETIME(6),
  invalidated_at DATETIME(6),
  CONSTRAINT uk_confirmation_token_hash UNIQUE (token_hash),
  CONSTRAINT fk_confirmation_token_registration FOREIGN KEY (pending_registration_id)
    REFERENCES pending_registration(id) ON DELETE CASCADE
);
CREATE INDEX ix_confirmation_token_registration ON confirmation_token(pending_registration_id);
