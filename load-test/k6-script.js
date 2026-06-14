import http from 'k6/http';
import { check, sleep } from 'k6';
import { Rate } from 'k6/metrics';

const BASE_URL = __ENV.BASE_URL || 'http://localhost:8080';
const USER_POOL_SIZE = Number(__ENV.USER_POOL_SIZE || 20);
const JSON_HEADERS = { 'Content-Type': 'application/json' };

// The gateway's RateLimitingFilter allows a fixed number of requests per
// window per key (X-User-Id, or client IP for unauthenticated routes - see
// gateway.rate-limit.* in api-gateway/application.yml, default 100/60s).
// A 429 from that filter is a successful "load shed", not an infrastructure
// failure, so it is tracked separately rather than counted as an error, and
// excluded from k6's built-in http_req_failed metric.
const rateLimited = new Rate('rate_limited_responses');
http.setResponseCallback(http.expectedStatuses(200, 201, 429));

export const options = {
  setupTimeout: '120s',
  scenarios: {
    // Steady stream of new registrations + logins, exercising the
    // unauthenticated /auth/** routes and JWT issuance under load.
    authentication: {
      executor: 'constant-arrival-rate',
      rate: 2,
      timeUnit: '1s',
      duration: '2m',
      preAllocatedVUs: 10,
      maxVUs: 30,
      exec: 'authFlow',
    },
    // Ramping pool of authenticated users repeatedly reading their own
    // profile, wallet balance/history, payment history and notifications -
    // the typical "open the app" read path through the gateway.
    authenticated_reads: {
      executor: 'ramping-vus',
      startVUs: 0,
      stages: [
        { duration: '30s', target: 20 },
        { duration: '1m30s', target: 20 },
        { duration: '30s', target: 0 },
      ],
      exec: 'authenticatedReadFlow',
    },
  },
  thresholds: {
    // Anything other than 200/201/429 (handled above via setResponseCallback).
    http_req_failed: ['rate<0.01'],
    http_req_duration: ['p(95)<500'],
    // Login is dominated by BCrypt(cost=12) verification; allow headroom
    // for that under sustained concurrent load.
    'http_req_duration{endpoint:login}': ['p(95)<800'],
    'http_req_duration{endpoint:balance}': ['p(95)<400'],
  },
};

function randomSuffix() {
  return `${Date.now()}_${Math.floor(Math.random() * 1000000)}`;
}

// 12-digit numeric phone number, random enough to be unique across both
// concurrent VUs and repeated runs against the same persistent database.
function randomPhone() {
  const ts = String(Date.now() % 1000000000).padStart(9, '0');
  const rand = String(Math.floor(Math.random() * 1000)).padStart(3, '0');
  return `${ts}${rand}`;
}

function registerAndLogin(emailPrefix) {
  const email = `${emailPrefix}_${randomSuffix()}@example.com`;
  const password = 'LoadTest123!';

  const registerRes = http.post(
    `${BASE_URL}/auth/register`,
    JSON.stringify({
      name: 'Load Test User',
      email,
      phone: randomPhone(),
      password,
    }),
    { headers: JSON_HEADERS, tags: { endpoint: 'register' } },
  );
  rateLimited.add(registerRes.status === 429);
  check(registerRes, {
    'register succeeded or was rate limited': (r) => r.status === 201 || r.status === 429,
  });

  const loginRes = http.post(
    `${BASE_URL}/auth/login`,
    JSON.stringify({ email, password }),
    { headers: JSON_HEADERS, tags: { endpoint: 'login' } },
  );
  rateLimited.add(loginRes.status === 429);
  check(loginRes, {
    'login succeeded or was rate limited': (r) => r.status === 200 || r.status === 429,
  });

  return loginRes.status === 200 ? loginRes.json() : null;
}

// setup() runs once before the test starts: build a pool of authenticated
// users shared by all VUs in the authenticated_reads scenario.
export function setup() {
  const users = [];
  for (let i = 0; i < USER_POOL_SIZE; i++) {
    let login = null;
    // Registration/login during setup is sequential and may hit the
    // per-IP rate limit (especially if a previous run saturated the
    // current 60s window) - back off and retry with a cap so setup
    // can't spin forever.
    for (let attempt = 0; login === null && attempt < 35; attempt++) {
      if (attempt > 0) {
        sleep(2);
      }
      login = registerAndLogin('loadtest_pool');
    }
    if (login === null) {
      throw new Error(`setup: could not register/login pool user ${i} after retries (rate limited)`);
    }
    users.push({ userId: login.userId, token: login.token });
  }
  return { users };
}

// Scenario: register + login a brand new user on every iteration.
export function authFlow() {
  registerAndLogin('loadtest_auth');
  sleep(1);
}

// Scenario: an authenticated user repeatedly reads their own data.
export function authenticatedReadFlow(data) {
  const user = data.users[__VU % data.users.length];
  const headers = { Authorization: `Bearer ${user.token}` };

  const requests = [
    ['profile', `${BASE_URL}/users/${user.userId}`],
    ['balance', `${BASE_URL}/wallets/me/balance`],
    ['wallet_transactions', `${BASE_URL}/wallets/me/transactions`],
    ['payment_transactions', `${BASE_URL}/payments/me/transactions`],
    ['notifications', `${BASE_URL}/notifications/me`],
  ];

  for (const [endpoint, url] of requests) {
    const res = http.get(url, { headers, tags: { endpoint } });
    rateLimited.add(res.status === 429);
    check(res, {
      [`${endpoint} succeeded or was rate limited`]: (r) => r.status === 200 || r.status === 429,
    });
  }

  sleep(2);
}
