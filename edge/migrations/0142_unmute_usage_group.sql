-- 0142：使用交流群（12）解除全员禁言；群主之后可在群设置里自行开关。
INSERT INTO conversation_settings (conversation_id, send_locked) VALUES (12, 0)
ON CONFLICT(conversation_id) DO UPDATE SET send_locked = 0;
