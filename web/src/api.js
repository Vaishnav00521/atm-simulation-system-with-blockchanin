// The access token lives only in memory; a refresh cookie that scripts cannot read restores it.
let token = null;
let renewing = null;
let onSignedOut = () => {};

export const setOnSignedOut = (handler) => { onSignedOut = handler; };
export const setToken = (value) => { token = value; };

const post = (path) => fetch(path, { method: 'POST', headers: { 'X-Requested-With': 'fetch' } });

export function renew() {
  renewing ??= (async () => {
    let response = await post('/api/auth/refresh');
    if (response.status === 409) {
      // Another tab renewed the session a moment ago; its cookie is now ours
      await new Promise((resolve) => setTimeout(resolve, 1000));
      response = await post('/api/auth/refresh');
    }
    if (!response.ok) return null;
    const data = await response.json();
    token = data.accessToken;
    return data;
  })().finally(() => { renewing = null; });
  return renewing;
}

export async function api(path, { method = 'GET', body, headers = {} } = {}) {
  const form = body instanceof FormData;
  const send = () => fetch(path, {
    method,
    headers: {
      ...(body && !form ? { 'Content-Type': 'application/json' } : {}),
      ...(token ? { Authorization: `Bearer ${token}` } : {}),
      ...headers,
    },
    body: form ? body : body && JSON.stringify(body),
  });
  let response = await send();
  if (response.status === 401 && !path.startsWith('/api/auth/') && !path.startsWith('/api/public/')) {
    if (await renew()) response = await send();
    else onSignedOut();
  }
  const text = await response.text();
  let data = null;
  try {
    data = text ? JSON.parse(text) : null;
  } catch {
    data = null;
  }
  if (!response.ok) throw new Error(data?.detail || `Request failed (${response.status})`);
  return data;
}

export async function signOut() {
  await post('/api/auth/logout');
  token = null;
  onSignedOut();
}
