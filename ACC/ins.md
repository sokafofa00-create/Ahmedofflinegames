# وصف المستودع: مجلد `ACC` لبيانات تطبيق Ahmedofflinegames للأندرويد

مرحباً. يحتوي هذا المستودع على مجلد باسم `ACC`، وهو عبارة عن تفريغ كامل لبيانات بيئة التشغيل المحلية الخاصة بتطبيق Ahmedofflinegames للأندرويد (المستخرجة من مسار `/data/data/com.ahmedofflinegames.android/`).

المطلوب هو فهم بنية هذا المجلد واستيعاب محتوياته وبيانات الاتصال والسيرفرات الموضحة أدناه للتعامل مع ملفاته برمجياً.

---

## أولاً: الهيكل العام للمجلد `ACC`

ينقسم المجلد إلى مسارين رئيسيين:

1. `ACC/shared_prefs/`: ملفات الإعدادات وتكوين الحساب والمصادقة بصيغة XML.
2. `ACC/databases/`: قواعد بيانات SQLite المحلية لتخزين الجلسات والبيانات الحية.

---

## ثانياً: ملفات التكوين والمصادقة والاتصال (`ACC/shared_prefs/`)

### 1. ملف هوية الحساب والمصادقة الأساسية (`androidMe.xml`)

- `meUUIDKey`: المعرف الفريد الثابت للحساب (UUID):
  `1ujgq4o3fcgh2-2ghz6q3btngmz`
- `meDeviceIDKey`: معرف الجهاز المرتبط بهذه الجلسة:
  `16`
- `meAuthTokenKey`: مفتاح التوثيق والمصادقة الداخلي (Signed 64-bit Int):
  `-3836099002662452580`

### 2. ملف اتصال وسيرفرات البث المباشر (`Grpc.xml`)

- `gsu`: معرف الحساب: `1ujgq4o3fcgh2-2ghz6q3btngmz`
- `gsd`: معرّف الجهاز للجلسة: `16`
- `gst`: توكن الجلسة المشفر (JWT Bearer Token):
  `eyJhbGciOiJIUzI1NiIsInR5cCI6IkpXVCJ9.eyJtIjp7ImEiOiJhbnN3ZXJlZCIsImFvIjoidG9rZW4ifSwiaXNzIjoicHJvZCIsInN1YiI6IjF1amdxNG8zZmNnaDItMmdoejZxM2J0bmdtejoxNiIsImV4cCI6MTc5NTczMDM5NSwiaWF0IjoxNzk1NzI4NTk1fQ.b0ZjhpzlU9VzqbLzOlFvf37oT5CpbrOFJIVDQD86UZE`
  - حمولة الـ JWT المفكوكة:
    `{"m":{"a":"answered","ao":"token"},"iss":"prod","sub":"1ujgq4o3fcgh2-2ghz6q3btngmz:16","exp":1795730395,"iat":1795728595}`
- يحتوي أيضاً على مفاتيح التشفير التبادلي لجلسات الاتصال المشفرة: من `exchmhash1` حتى `exchmhash14`.

### 3. ملف روابط ونقاط نهاية الخوادم الرسمية (`environment.xml`)

- سيرفر الألعاب وملفات CDN:
  `https://games-prod.ahmedofflinegamescdn.com`
- سيرفر الوسائط وملفات الأصول الحركية:
  `https://game-assets-prod.ahmedofflinegamescdn.com`
- سيرفرات المصادقة والمتجر الداخلي:
  - `https://ahmedofflinegamesapp.com/in-app/auth`
  - `https://ahmedofflinegamesapp.com/in-app/shop`
  - البوابة العامة: `https://open.ahmedofflinegamesapp.com`
- سيرفرات الصور الشخصية:
  - تحميل: `https://profile-prod.ahmedofflinegamescdn.com`
  - رفع: `https://mediaproxy-prod.ahmedofflinegamescorp.com/profile_picture/`
- سيرفر تقارير ومراقبة العميل:
  `https://clientmonitor-prod.ahmedofflinegamescorp.com/report`

### 4. ملفات إضافية هامة

- `b.xml`: يحوي إعدادات إصدار التطبيق الداخلي (`AhmedofflinegamesInternalVersionKey = 54`) واللغة والمنطقة (`US`).
- `FriendManagerPreferences.xml`: تفضيلات مزامنة وإدارة جهات الاتصال.
- `groupsPref.xml` و `BlockedUsers.xml`: إعدادات المجموعات وقائمة المحظورين.

---

## ثالثاً: قواعد البيانات المحلية (`ACC/databases/`)

### 1. قاعدة البيانات الأساسية (`d`)

قاعدة بيانات SQLite3 قياسية تحتوي على الجداول الأساسية للتطبيق، وأهمها:

- `psessions`: تخزين بيانات الجلسات والغرف الحالية والسابقة ومحتوى الرسائل وتفاصيل المعرّفات.
- `friendStatus`: حالات الأصدقاء والاتصال والمزامنة.
- `ui`: معلومات وسجلات المستخدمين (User Information).
- `gameInvites`: سجل الدعوات الواردة والصادرة.
- `myRanks` و `leaderBoards`: إحصائيات الترتيب والتقييمات.
- `gdsQueues`: طوابير الانتظار والبيانات المعلقة.

### 2. قواعد بيانات مساعدة

- `ahmedofflinegames_data`: إعدادات الكاش ومزامنة البيانات المؤقتة.
- `buffered_logs.db`: سجلات وتفاصيل العمليات غير المتزامنة.
- `downloader`: سجل تنزيل الحزم والملفات.

---

## رابعاً: إرشادات التعامل مع هذه البيانات برمجياً

- لقراءة إعدادات الحساب والمصادقة: يمكن استخدام أي قارئ XML قياسي للوصول إلى عناصر `<map>` داخل مجلد `shared_prefs`.
- لقراءة وفحص الجداول: يمكن الاتصال مباشرة بملف قاعدة البيانات `ACC/databases/d` عبر مكتبة `sqlite3`.
- في حال إنشاء اتصالات برمجية أو فحص البيانات الشبكية: يُعتمد على `meUUIDKey` و `meDeviceIDKey` و `gst` (JWT Token) كبيانات تعريفية أساسية.

---

يرجى تأكيد قراءة واستيعاب هذه البنية لتكون جاهزاً لأي مهام برمجية أو استعلامات لاحقة.
