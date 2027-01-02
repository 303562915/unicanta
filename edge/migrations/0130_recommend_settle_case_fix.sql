-- 0130：补结算「票数已达标、applied 还是 0」的推荐条目。
--
-- 线上投票写侧（vote-write.js → settleRecommendations）原先拿表里原样的 URL 去比
-- `lower(s.url)`；GitHub 的 owner/repo 带大写时一行都匹配不到，票数满了 applied 也不置 1。
-- 代码已在 submit-write.js 的 settleRecommendations 里把 URL 归一成小写（含 trim），
-- 这份迁移把存量受影响的条目按同一判据补上：认同票 >= 10 且认同率 >= 80%
-- （10:2 通过、10:3 不通过），只动 applied = 0 的行。

UPDATE recommend_suggestions
   SET applied = 1
 WHERE applied = 0
   AND id IN (
     SELECT s.id
       FROM recommend_suggestions s
      WHERE (SELECT count(*) FROM recommend_votes v WHERE v.suggestion_id = s.id AND v.agree = 1) >= 10
        AND (SELECT count(*) FROM recommend_votes v WHERE v.suggestion_id = s.id AND v.agree = 1) * 5
            >= ((SELECT count(*) FROM recommend_votes v WHERE v.suggestion_id = s.id AND v.agree = 1)
              + (SELECT count(*) FROM recommend_votes v WHERE v.suggestion_id = s.id AND v.agree = 0)) * 4
   );
