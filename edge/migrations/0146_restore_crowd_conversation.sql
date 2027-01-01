-- 仅修复已核实的孤立众筹群。沿用原群号和成员设置，不重拉已退群者，不改认筹记录。
INSERT INTO conversations (id, kind, title, created_by, created_at, last_message_at)
SELECT 122, 'group', substr(a.name || ' ' || date(a.created_at, '+8 hours'), 1, 120),
       a.author_id, a.created_at, strftime('%Y-%m-%dT%H:%M:%f000Z', 'now')
FROM crowd_airports_visible a
WHERE a.id = '1798396933482600' AND a.group_id = '122' AND a.author_id <> ''
  AND EXISTS (SELECT 1 FROM conversation_members m WHERE m.conversation_id = 122 AND m.member = a.author_id)
ON CONFLICT(id) DO NOTHING;
