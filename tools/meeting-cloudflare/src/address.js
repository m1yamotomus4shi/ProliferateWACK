// Proliferate relay for Cloudflare Workers. Copyright (C) 2026 Smiles; see NOTICE.md. GPL-3.0-or-later (see bridge/LICENSE).

/**
 * Whose limits count. CF-Connecting-IP is written by Cloudflare, a client can't forge it. (CLIENT_IP_HEADER is for tests; of a list the LAST
 * entry counts, as in Relay.java.) An IPv6 home has a whole /64 of addresses and can change them at will: the /64 is the address.
 */
export function address(headers, name) {
  const ip = (name && headers.get(name) || headers.get('CF-Connecting-IP') || '').split(',').map(s => s.trim()).filter(Boolean).pop() || 'unknown';
  if (!ip.includes(':') || ip.includes('.')) return ip;
  const [head, tail] = ip.toLowerCase().split('::'), a = head ? head.split(':') : [], b = tail ? tail.split(':') : [];
  const all = tail === undefined ? a : [...a, ...Array(Math.max(0, 8 - a.length - b.length)).fill('0'), ...b];
  return all.slice(0, 4).map(g => g.replace(/^0+(?=.)/, '')).join(':') + '::/64';
}
