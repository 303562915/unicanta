-- 0104_airport_signup_links.sql
-- 把 D1 里已有目录邀请链接、但机场条目仍只存裸官网的机场修正为带邀请码的注册链接。
-- 来源：site/airports/catalog.json 的 signupUrl；只改缺链接的条目，已有邀请链接的不动。
-- 快照行写入同 id 的本机权威行，视图会用它覆盖快照；幂等：重复执行结果一致。

UPDATE airport_entries
   SET url = CASE id WHEN '10' THEN 'https://xn--4gqx1hgtfdmt.com/#/register?code=fAkZoq76' WHEN '12' THEN 'https://sanfen.gonghailin.xin/register?code=uA0Gdq7u' WHEN '13' THEN 'https://hongxingdl.one/web/#/login?code=JGmsKGPT' WHEN '15' THEN 'https://bajie.la/register?aff=nfoJuCis' WHEN '16' THEN 'https://spiderapp.cc/#/register?code=mSQEyDaP' WHEN '21' THEN 'https://v2.nanoport.xyz/app#/register?code=LPslMroN' WHEN '22' THEN 'https://xn--mesr8b36x.net/#/register?code=KqHDXHGU' WHEN '23' THEN 'https://web1.yyds2-doraemon.site/login/register?invite_code=RFd4ZWTT' WHEN '25' THEN 'https://www.sibker.com/register?invite_code=sfu8yN3N' WHEN '26' THEN 'https://st2.hosbb.com/#/register?code=4M6hOujT' WHEN '27' THEN 'https://niva.sh/r/3at5' WHEN '32' THEN 'https://xn--9kqs1lo79d.com/#/register?code=CwChUeoB' WHEN '33' THEN 'https://dash.fscloud.cc/#/register?code=xMRcsDEU' WHEN '35' THEN 'https://china.69yun69.net/auth/register?code=Q94R8X' WHEN '36' THEN 'https://www.9527.bot/?code=BTvXgktY' WHEN '40' THEN 'https://portal.loveyesha.com/#/register?code=aVPCqLNQ' WHEN '47' THEN 'https://www.paopao.dog/#/register?code=cPb556mf' WHEN '50' THEN 'https://xn--mes358a9urctx.com/#/register?code=JIhDoAJH' WHEN '51' THEN 'https://xue-shan.com/#/register?code=PhRKkmfR' WHEN '54' THEN 'https://www.xn--mes995ajya725k.com/#/register?code=YSO4nPei' WHEN '55' THEN 'https://www.bbxy01.net/v2/register?code=ekh8wvjY' WHEN '58' THEN 'https://cshjc.net/register?code=KjKWSGUY' WHEN '60' THEN 'https://mly518.com/#/register?code=X1vlp3Qe' WHEN '63' THEN 'https://cloud.runwayhz.com/#/landing?code=dEXg813b' WHEN '74' THEN 'https://x1.ttcttc.net/#/register?code=dP6CnrQP' WHEN '75' THEN 'https://www.naiyun.vip/i/ri6BKD0Z' WHEN '83' THEN 'https://xn--9kqz23b19z.com/#/register?code=cf3kbbma' WHEN '88' THEN 'https://feimiaoyun.xyz/#/register?code=d6BwB4fz' WHEN '89' THEN 'https://4uhlhl.alinode.top/index.php/#/register?code=A9NUEBNI' WHEN '9' THEN 'https://mitce.io/aff.php?aff=56760' END
 WHERE id IN ('10', '12', '13', '15', '16', '21', '22', '23', '25', '26', '27', '32', '33', '35', '36', '40', '47', '50', '51', '54', '55', '58', '60', '63', '74', '75', '83', '88', '89', '9');

INSERT INTO airport_entries (
  id, name, kind, url, subscribe_url, summary, author, author_id, approved, detail_json, created_at, updated_at
)
SELECT
  s.id,
  substr(s.name, 1, 60),
  CASE WHEN s.kind IN ('airport', 'self', 'residential') THEN s.kind ELSE 'airport' END,
  CASE s.id WHEN '10' THEN 'https://xn--4gqx1hgtfdmt.com/#/register?code=fAkZoq76' WHEN '12' THEN 'https://sanfen.gonghailin.xin/register?code=uA0Gdq7u' WHEN '13' THEN 'https://hongxingdl.one/web/#/login?code=JGmsKGPT' WHEN '15' THEN 'https://bajie.la/register?aff=nfoJuCis' WHEN '16' THEN 'https://spiderapp.cc/#/register?code=mSQEyDaP' WHEN '21' THEN 'https://v2.nanoport.xyz/app#/register?code=LPslMroN' WHEN '22' THEN 'https://xn--mesr8b36x.net/#/register?code=KqHDXHGU' WHEN '23' THEN 'https://web1.yyds2-doraemon.site/login/register?invite_code=RFd4ZWTT' WHEN '25' THEN 'https://www.sibker.com/register?invite_code=sfu8yN3N' WHEN '26' THEN 'https://st2.hosbb.com/#/register?code=4M6hOujT' WHEN '27' THEN 'https://niva.sh/r/3at5' WHEN '32' THEN 'https://xn--9kqs1lo79d.com/#/register?code=CwChUeoB' WHEN '33' THEN 'https://dash.fscloud.cc/#/register?code=xMRcsDEU' WHEN '35' THEN 'https://china.69yun69.net/auth/register?code=Q94R8X' WHEN '36' THEN 'https://www.9527.bot/?code=BTvXgktY' WHEN '40' THEN 'https://portal.loveyesha.com/#/register?code=aVPCqLNQ' WHEN '47' THEN 'https://www.paopao.dog/#/register?code=cPb556mf' WHEN '50' THEN 'https://xn--mes358a9urctx.com/#/register?code=JIhDoAJH' WHEN '51' THEN 'https://xue-shan.com/#/register?code=PhRKkmfR' WHEN '54' THEN 'https://www.xn--mes995ajya725k.com/#/register?code=YSO4nPei' WHEN '55' THEN 'https://www.bbxy01.net/v2/register?code=ekh8wvjY' WHEN '58' THEN 'https://cshjc.net/register?code=KjKWSGUY' WHEN '60' THEN 'https://mly518.com/#/register?code=X1vlp3Qe' WHEN '63' THEN 'https://cloud.runwayhz.com/#/landing?code=dEXg813b' WHEN '74' THEN 'https://x1.ttcttc.net/#/register?code=dP6CnrQP' WHEN '75' THEN 'https://www.naiyun.vip/i/ri6BKD0Z' WHEN '83' THEN 'https://xn--9kqz23b19z.com/#/register?code=cf3kbbma' WHEN '88' THEN 'https://feimiaoyun.xyz/#/register?code=d6BwB4fz' WHEN '89' THEN 'https://4uhlhl.alinode.top/index.php/#/register?code=A9NUEBNI' WHEN '9' THEN 'https://mitce.io/aff.php?aff=56760' END,
  '',
  substr(coalesce(s.summary, ''), 1, 400),
  substr(coalesce(s.author, ''), 1, 60),
  CASE WHEN length(trim(coalesce(s.author_id, ''))) BETWEEN 1 AND 60 THEN trim(s.author_id) ELSE 'admin' END,
  s.approved,
  s.detail_json,
  CASE WHEN length(s.created_at) = 27 AND substr(s.created_at, 20, 1) = '.' AND substr(s.created_at, 27, 1) = 'Z'
       THEN s.created_at
       ELSE strftime('%Y-%m-%dT%H:%M:%f', 'now') || '000Z' END,
  strftime('%Y-%m-%dT%H:%M:%f', 'now') || '000Z'
FROM airport_entries_snapshot s
WHERE s.id IN ('10', '12', '13', '15', '16', '21', '22', '23', '25', '26', '27', '32', '33', '35', '36', '40', '47', '50', '51', '54', '55', '58', '60', '63', '74', '75', '83', '88', '89', '9')
  AND NOT EXISTS (SELECT 1 FROM airport_entries e WHERE e.id = s.id);
