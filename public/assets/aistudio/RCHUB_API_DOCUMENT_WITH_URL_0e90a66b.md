# RCHUB API — ডকুমেন্ট

এই API দিয়ে বট থেকে **ব্যালেন্স দেখা**, **Range-এ নাম্বার রিকোয়েস্ট পাঠানো**, **OTP রিসিভ করা** এবং **লাইভ Facebook Range দেখা** যায়।

> ⚠️ এটি **শুধু RCHUB বটের** জন্য। অন্য কোনো panel-এর Base URL বা `mauthapi` হেডারে এই ডকুমেন্ট কাজ করবে না, আবার RCHUB key অন্য panel-এও চলবে না।

---

## 1. Quick Start

| বিষয় | মান |
|---|---|
| Base URL | `https://sidbuyermukter-somrat.q9s.zero-bot.org/rchub/v1` |
| API Key | বটের **API DOCUMENT** বাটনে দেখায় |
| Key ফরম্যাট | `RCHUBKEY` + ৭টি সংখ্যা (মোট ১৫ অক্ষর), যেমন `RCHUBKEY4829157` |
| Auth Header | `X-RCHUB-KEY: YOUR_KEY` |
| বিকল্প | URL এ `?key=YOUR_KEY` |
| Format | সব রেসপন্স JSON |

Key লিক হলে বটে **Regenerate Key** চাপুন, পুরনো key সাথে সাথে বন্ধ হবে।

---

## 2. Response Format

```json
{
  "service": "RCHUB",
  "success": true,
  "code": 200,
  "status": "ok",
  "data": { },
  "message": "ok",
  "request_id": "a1b2c3d4e5f6"
}
```

| Field | অর্থ |
|---|---|
| `success` | সফল হলে `true` |
| `code` | রেজাল্ট কোড (নিচে Error Codes) |
| `status` | `ok`, `waiting`, `out_of_stock`, `not_found`, `unauthorized`, `forbidden`, `bad_request`, `unavailable` |
| `data` | আসল ডাটা, ব্যর্থ হলে `null` |
| `request_id` | ট্র্যাকিং আইডি |

---

## 3. কীভাবে কাজ করে

1. `POST /number/request` দিয়ে Range থেকে নাম্বার নিন।
2. নাম্বারটি অ্যাপে বসিয়ে OTP পাঠাতে বলুন।
3. `GET /number/otp?number=...&wait=25` কল করুন।
4. OTP এলে Range-এর রেট অনুযায়ী ব্যালেন্সে টাকা যোগ হবে (`GET /account/balance`)।

নাম্বার নেওয়ার পর **৩০ মিনিট** সেটি আপনার সাথে লিংক থাকে, এরপর `/number/otp` এ `404` আসবে।

---

## 4. Endpoints

### 4.1 `GET /` — API চালু আছে কিনা
Base URL ব্রাউজারে খুললে দেখা যাবে। Key লাগে না।

### 4.2 `GET /account/balance` — ব্যালেন্স দেখা

```bash
curl "https://sidbuyermukter-somrat.q9s.zero-bot.org/rchub/v1/account/balance" -H "X-RCHUB-KEY: YOUR_KEY"
```
```json
{
  "service": "RCHUB", "success": true, "code": 200, "status": "ok",
  "data": { "user_id": 123456789, "balance": 12.5, "total_otps": 48, "currency": "TK" },
  "message": "ok"
}
```

### 4.3 `POST /number/request` — Range এ নাম্বার রিকোয়েস্ট

| Field | Required | বর্ণনা |
|---|---|---|
| `range` | হ্যাঁ | Range (যেমন `26134` বা `SLVN-ETH-3`)। শেষের `X`/`XXX` বাদ যাবে |
| `callback_url` | না | OTP এলে এই পাবলিক URL এ POST হবে |

```bash
curl -X POST "https://sidbuyermukter-somrat.q9s.zero-bot.org/rchub/v1/number/request" \
  -H "X-RCHUB-KEY: YOUR_KEY" -H "Content-Type: application/json" \
  -d '{"range":"26134"}'
```
```json
{
  "service": "RCHUB", "success": true, "code": 200, "status": "ok",
  "data": {
    "full_number": "+251922931099",
    "national_number": "922931099",
    "no_plus_number": "251922931099",
    "country": "Ethiopia",
    "operator": ""
  },
  "message": "number allocated"
}
```

**স্টক নেই (HTTP 200):** `code: 4004`, `status: "out_of_stock"`, `data: null`। কিছুক্ষণ পর আবার চেষ্টা করুন বা অন্য Range নিন।

### 4.4 `GET /number/otp` — OTP রিসিভ

| Param | Required | বর্ণনা |
|---|---|---|
| `number` | হ্যাঁ | `no_plus_number` বা `full_number` |
| `wait` | না | সর্বোচ্চ কত সেকেন্ড অপেক্ষা (০–৩০) |

```bash
curl "https://sidbuyermukter-somrat.q9s.zero-bot.org/rchub/v1/number/otp?number=251922931099&wait=25" -H "X-RCHUB-KEY: YOUR_KEY"
```

**OTP পেলে:** `status: "ok"`, `data` তে `number`, `otp`, `message`, `service`, `range`, `time` (ms)।
**এখনো আসেনি:** `status: "waiting"`, `data: null`।
**অচেনা/মেয়াদ শেষ:** HTTP `404`।

### 4.5 `GET /otp/history` — সাম্প্রতিক OTP তালিকা
আপনার একাউন্টের সর্বশেষ OTP গুলো (নতুন আগে)। `data.otps[]` তে `otp_id`, `number`, `message`, `time`, `otp`, `service`।

### 4.6 `GET /range/list` — Range ও রেট

- সব Range: `GET /range/list`
- সার্ভিস অনুযায়ী (busiest আগে): `GET /range/list?service=facebook`

প্রতিটি Range এ `range`, `provider`, `rate` (TK/OTP), এবং সার্ভিস দিলে `hits`, `high_traffic` থাকে।

### 4.7 `GET /range/live` — লাইভ Facebook Range

এখন কোন Range-এ সবচেয়ে বেশি OTP আসছে তা দেখায়।

| Param | ডিফল্ট | বর্ণনা |
|---|---|---|
| `service` | `facebook` | সার্ভিসের নাম |
| `limit` | `20` | সর্বোচ্চ ১০০ |

```bash
curl "https://sidbuyermukter-somrat.q9s.zero-bot.org/rchub/v1/range/live?service=facebook&limit=10" -H "X-RCHUB-KEY: YOUR_KEY"
```

`data.ranges[]` তে `range`, `provider`, `rate`, `hits`, `high_traffic`, `last_at`। `high_traffic: true` ও বেশি `hits` যে Range-এর, সেটা দিয়ে `/number/request` করলে OTP পাওয়ার সম্ভাবনা বেশি।

### 4.8 `GET /service/live` — চালু সার্ভিস ও Range
যেসব সার্ভিসে এখন নাম্বার/OTP চালু আছে তার তালিকা।

### 4.9 `GET /live/feed` — লাইভ হিট
সাম্প্রতিক OTP হিট (OTP কোড `****` দিয়ে মাস্ক করা)।

---

## 5. Webhook (`callback_url`)

`/number/request` এ `callback_url` দিলে OTP আসামাত্র আপনার সার্ভারে `POST` (JSON) যাবে:

```json
{
  "event": "otp",
  "otp_id": "2519229310991731526800000",
  "number": "251922931099",
  "otp": "849201",
  "message": "849201 is your Facebook code",
  "service": "Facebook",
  "range": "26134",
  "time": 1731526800000
}
```

URL অবশ্যই পাবলিক `http(s)` হতে হবে এবং ৫ সেকেন্ডের মধ্যে রেসপন্স দিতে হবে।

---

## 6. Error Codes

| HTTP | `code` | `status` | কারণ |
|---|---|---|---|
| 400 | 400 | `bad_request` | প্যারামিটার ভুল/অনুপস্থিত |
| 401 | 401 | `unauthorized` | Key ভুল বা নেই (ফরম্যাট `RCHUBKEY` + ৭ সংখ্যা (মোট ১৫ অক্ষর)) |
| 403 | 403 | `forbidden` | অ্যাকাউন্ট ব্যান বা API বন্ধ |
| 404 | 404 | `not_found` | নাম্বার অচেনা বা মেয়াদ শেষ |
| 200 | 4004 | `out_of_stock` | নাম্বার স্টক নেই |
| 200 | 200 | `waiting` | নাম্বার সচল, OTP এখনো আসেনি |
| 503 | 503 | `unavailable` | সার্ভিস সাময়িক ব্যস্ত |

---

## 7. Python Example

```python
import time, requests

BASE = "https://sidbuyermukter-somrat.q9s.zero-bot.org/rchub/v1"
HEAD = {"X-RCHUB-KEY": "RCHUBKEY0000000"}   # আপনার key

print(requests.get(f"{BASE}/account/balance", headers=HEAD, timeout=15).json()["data"])

r = requests.post(f"{BASE}/number/request", headers=HEAD, json={"range": "26134"}, timeout=15).json()
if r["success"]:
    num = r["data"]["no_plus_number"]
    print("Number: +" + num)
    end = time.time() + 120
    while time.time() < end:
        o = requests.get(f"{BASE}/number/otp", headers=HEAD,
                         params={"number": num, "wait": 25}, timeout=40).json()
        if o["status"] == "ok":
            print("OTP:", o["data"]["otp"]); break
        if o["code"] == 404:
            break
else:
    print(r["code"], r["message"])
```

## 8. টিপস

- `/number/otp` এ সবসময় `wait=25` দিন, টাইমআউট কমপক্ষে ৪০ সেকেন্ড রাখুন।
- `4004` এলে ২–৩ সেকেন্ড পর রিট্রাই করুন বা `/range/live` থেকে অন্য Range নিন।
- ২–৩ মিনিটে OTP না এলে নতুন নাম্বার নিন।
- ব্যালেন্স উইথড্র বটের **WITHDRAWAL** অপশন থেকে করতে হবে।
