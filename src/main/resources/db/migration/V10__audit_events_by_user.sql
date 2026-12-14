-- A person's activity is read by their name. Without this every such read went through
-- the whole table, which kept the database busy once there were many people.
CREATE INDEX idx_audit_events_user_time ON audit_events (username, timestamp);
