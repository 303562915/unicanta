-- 0131：软件反馈回复线程。
-- 管理员可在后台回复，反馈提交人可在客户端继续留言；回复内容同时在反馈详情与客户端展示。

CREATE TABLE IF NOT EXISTS bug_report_replies (
  id INTEGER PRIMARY KEY AUTOINCREMENT,
  report_id INTEGER NOT NULL REFERENCES bug_reports(id) ON DELETE CASCADE,
  author_type TEXT NOT NULL CHECK (author_type IN ('admin', 'user')),
  author_id TEXT NOT NULL DEFAULT '',
  author_name TEXT NOT NULL DEFAULT '',
  body TEXT NOT NULL CHECK (length(body) BETWEEN 1 AND 4000),
  created_at TEXT NOT NULL
) STRICT;

CREATE INDEX IF NOT EXISTS bug_report_replies_report_id
  ON bug_report_replies (report_id, id ASC);
