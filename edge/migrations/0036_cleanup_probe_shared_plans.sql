-- 清掉线上联调留下的探针清单（0035 的邻居，纯数据清理，不动结构）。
--
-- 背景：`edge-live-writes.yml` 每次跑都会往 `shared_plans` 里插一份标题固定为 `__probe share` 的清单
-- （两个假应用 `probe.one` / `probe.two`、无图标、随机测试身份）。它们的推荐数是测试脚本自己投的，
-- 于是按「推荐多的在前」挤在推荐页第三格最前面 —— 用户打开分享页看到的第一屏全是探针，
-- 真实清单（例如「测试」）反而被压到下面。
--
-- 只删标题精确等于 `__probe share` 的行：那是脚本写死的字面量，真实用户不会用这个名字；
-- 模糊匹配（like '__probe%'）会误伤将来可能出现的别的探针命名，不值得。
--
-- 幂等：第二遍重放时这些行已经不存在，`DELETE 0`，`d1_migrations` 的两遍校验照样通过。

delete from shared_plan_votes
 where plan_id in (select id from shared_plans where title = '__probe share');

delete from shared_plans where title = '__probe share';
