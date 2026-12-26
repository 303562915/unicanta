const LABELS: Record<string, string> = {
  id: 'ID', domain: '类型', title: '标题', body: '正文', author: '作者', author_id: '作者ID',
  source: '来源', hidden: '已隐藏', created_at: '创建时间', updated_at: '更新时间', reason: '原因',
  status: '状态', note: '备注', pkg: '包名', url: '链接', name: '名称', kind: '类型', airport_id: '机场ID',
  user_id: '用户ID', conversation_id: '群组ID', group_id: '群组ID', plan_id: '方案ID', post_id: '帖子ID',
  member: '成员', member_name: '成员名', device_key: '设备指纹', token: 'Token指纹', token_fingerprint: 'Token指纹',
  device_fingerprint: '设备指纹', visibility: '可见性', review_status: '审核状态', action: '动作', actor: '操作者',
  target_id: '对象ID', target_type: '目标类型', rating: '评分', content: '内容', detail: '详情', description: '描述',
  intro: '简介', announcement: '公告', tags: '标签', price: '价格', stock: '库存', active: '启用', approved: '已通过',
  agrees: '赞成数', disagrees: '反对数', error_code: '错误码', stage: '阶段', outcome: '结果', canta_version: 'UniCanta版本',
  model: '机型', codename: '代号', rom: '系统', rom_version: '系统版本', sdk: 'Android版本', at: '时间',
  removed_at: '移除时间', archived_at: '归档时间', published_at: '发布时间', payment_time: '付款时间',
};

export function labelColumn(key: string): string {
  const normalized = key.trim().toLowerCase().replace(/\s+/g, '_');
  if (LABELS[normalized]) return LABELS[normalized];
  return key.replace(/_/g, ' ').replace(/\b\w/g, (char) => char.toUpperCase());
}
