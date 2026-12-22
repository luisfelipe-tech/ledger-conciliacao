import http from 'k6/http';
import { check } from 'k6';
import { SharedArray } from 'k6/data';

const BASE_URL = __ENV.BASE_URL || 'http://localhost:8080';

const accountIds = new SharedArray('accountIds', function () {
  return JSON.parse(open(__ENV.ACCOUNTS_FILE || '/scripts/accounts.json'));
});

export const options = {
  scenarios: {
    transfers: {
      executor: 'constant-arrival-rate',
      rate: Number(__ENV.RATE || 200),
      timeUnit: '1s',
      duration: __ENV.DURATION || '30s',
      preAllocatedVUs: Number(__ENV.PRE_ALLOCATED_VUS || 50),
      maxVUs: Number(__ENV.MAX_VUS || 200),
    },
  },
  thresholds: {
    http_req_duration: ['p(95)<300'],
    'http_req_failed{status:5xx}': ['rate==0'],
  },
};

export default function () {
  const fromIdx = Math.floor(Math.random() * accountIds.length);
  let toIdx = Math.floor(Math.random() * (accountIds.length - 1));
  if (toIdx >= fromIdx) {
    toIdx += 1;
  }

  const payload = JSON.stringify({
    fromAccountId: accountIds[fromIdx],
    toAccountId: accountIds[toIdx],
    amount: '1.00',
  });

  const params = {
    headers: {
      'Content-Type': 'application/json',
      'Idempotency-Key': `k6-${__VU}-${__ITER}-${Date.now()}`,
    },
  };

  const res = http.post(`${BASE_URL}/transfers`, payload, params);

  check(res, {
    'status is 201': (r) => r.status === 201,
    'no 5xx error': (r) => r.status < 500,
  });
}
