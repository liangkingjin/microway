export function getUrlParam(name) {
  // hash 路由下 query 在 window.location.hash 中，先尝试解析 hash 内 query，再回退 location.search
  const hash = window.location.hash.split('?')[1]
  const search = window.location.search.length ? window.location.search.substr(1) : (hash || '')
  const reg = new RegExp('(^|&)' + name + '=([^&]*)(&|$)', 'i')
  const r = search.match(reg)
  if (r != null) return decodeURI(r[2])
  return ''
}
