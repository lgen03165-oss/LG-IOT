-- 旧档案不能凭一次历史发布断言当前草稿一致，等待管理员核对。
ALTER TABLE iot_access_gateway ADD COLUMN IF NOT EXISTS draft_pending boolean NOT NULL DEFAULT true;
COMMENT ON COLUMN iot_access_gateway.draft_pending IS '草稿是否需要发布，回退快照不覆盖草稿';
