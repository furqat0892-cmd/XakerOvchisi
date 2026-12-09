# CyberGuard

Android himoya ilovasi: telefon yordamida xakerlarni va shubhali faoliyatni aniqlaydi.

## Bo'limlar
- **Tuzoq (honeypot):** soxta SSH/Telnet/HTTP/ADB/MySQL/RDP/Redis/FTP/SMB/VNC portlarini ochadi, ulanishga uringan IP'ni, uning
  taxminiy joylashuvini (mamlakat/shahar, ipapi.co orqali) va necha marta urinishini qayd etadi; 3+ marta
  urinishlar "XAVFLI IP" deb belgilanadi. Telefon xotirasida jozibador nomli "o'lja" (canary) fayllar
  turadi — ularga kimdir tegsa (ochsa, o'chirsa, ko'chirsa) darhol ogohlantirish keladi. Batareya
  cheklovidan chiqarish tugmasi bor (Xiaomi/Redmi'da fon xizmati o'chib qolmasligi uchun), va telefon
  qayta yoqilsa tuzoq avtomatik qayta ishga tushadi.
- **Tarmoq:** Wi-Fi tarmog'idagi qurilmalarni topadi (IP, MAC manzil, ishlab chiqaruvchisi), yangi
  qurilma chiqsa ogohlantiradi. Telefon hozir (bizning DNS kuzatuvimizdan boshqa) VPN orqali
  ulangan bo'lsa, shuni ham ko'rsatadi. DNS kuzatuvi yoqilgan bo'lsa, telefon qaysi domenlarga
  so'rov yuborgani (bloklangan yoki yo'q, imkon bo'lsa — qaysi ilova tomonidan, Android 10+ da)
  ro'yxat qilib ko'rsatiladi. Tarmoqda ARP spoofing (birov o'zini boshqa qurilma, masalan router,
  sifatida ko'rsatishi) belgisi — bitta MAC manzil bir nechta IP uchun javob berayotgani —
  aniqlansa, alohida ogohlantiradi. Tuzoq yoqilganda fonda mobil tarmoq turini ham kuzatib boradi
  — tezkor (4G/3G) dan kutilmaganda eski (2G) rejimga tushib qolish, SMS/qo'ng'iroqni ushlab
  qolish uchun ishlatiladigan soxta baza stansiyasi (IMSI-catcher) hujumining mumkin bo'lgan
  belgisi sifatida ogohlantiriladi (100% kafolat emas — yomon qamrovda ham shunday ko'rinishi
  mumkin). DNS kuzatuvi yoqilgan bo'lsa, so'ralgan har bir domen global tahdid razvedkasi bazasi
  (abuse.ch "URLhaus" — zararli dastur tarqatish/boshqaruvi uchun ishlatilayotgani real xavfsizlik
  tadqiqotchilari tomonidan TASDIQLANGAN domenlar ro'yxati, bepul, minglab xavfsizlik tashkiloti
  foydalanadi) bilan ham solishtiriladi — mos kelsa, heuristika yoki VirusTotal kutilmasdan DARHOL
  bloklanadi. Ro'yxat 12 soatda bir marta avtomatik yangilanadi, yoki "Tarmoq" bo'limidan qo'lda
  yangilash mumkin.
- **Ilovalar:** xavfli ruxsatlar, maxsus imkoniyatlar, yashirin va rasmiy do'kondan tashqari ilovalar.
  Alohida e'tibor bilan — mikrofon, qo'ng'iroqlar tarixi yoki SMS'ga kira oladigan, va shu bilan birga
  yashirin/ishonchsiz manbadan o'rnatilgan ilova topilsa — "suhbat/SMS kuzatuvi xavfi" ogohlantirishi
  beriladi (Jurnal va sozlangan bo'lsa Telegram orqali, har bir ilova uchun bir marta). Bu uchinchi
  shaxsni ANIQLAMAYDI va tarmoq/operator darajasidagi tinglovni ko'rsata olmaydi (bu texnik jihatdan
  telefondan aniqlab bo'lmaydi) — faqat telefondagi ilovalar ruxsatlarini tekshiradi va shubhali
  ilovani ko'rsatadi (Telegram, WhatsApp kabi tanilgan xabar/qo'ng'iroq ilovalari bundan mustasno —
  ularda bu ruxsatlar tabiiy). Shuningdek, telefon biror ilova orqali "Qurilma egasi" (Device
  Owner) yoki "Profil egasi" (Profile Owner, ish profili) holatida ekanini, va qurilmaga qo'yilgan
  aniq cheklovlar ro'yxatini (masalan, VPN/Wi-Fi sozlamalarini o'zgartirish taqiqlangan) aniqlab
  ko'rsatadi. Telefonga yangi ilova o'rnatilgan zahoti avtomatik tekshirib, shubhali bo'lsa darhol
  ogohlantiradi (xohlasa o'chirib qo'yish mumkin). Har bir shubhali ilova uchun uning DNS
  so'rovlarini (domen nomlarini) blokdan chiqarish/blokdash tugmasi bor — bu faqat DNS kuzatuvi
  yoqilganda ishlaydi va faqat domen orqali ulanishni to'xtatadi (to'g'ridan-to'g'ri IP orqali
  ulanishni to'xtata olmaydi — bu telefon ilovasi doirasida halol qila oladigan narsa shu). Har bir
  ilovaning ruxsatlari oxirgi tekshiruvdan beri qanday o'zgargani kuzatiladi — agar ilova (masalan
  yangilanishdan keyin) birdan yangi xavfli ruxsat (SMS, mikrofon, kamera va h.k.) olsa, bu alohida
  ogohlantirish sifatida ko'rsatiladi. CyberGuard ekranda ochiq turgan vaqtda nusxa olish buferini
  (clipboard) ham kuzatadi — agar nusxa olingan matn (masalan, karta raqami yoki kripto hamyon
  manzili) juda qisqa vaqt ichida fondagi boshqa dastur tomonidan sizga bildirmasdan almashtirilsa
  ("clipboard hijacking"), darhol ogohlantiradi (Android cheklovi tufayli bu faqat ilova ochiq
  turganda ishlaydi).
- **APK:** biror kimdir yuborgan APK yoki boshqa faylni VirusTotal (60+ antivirus) orqali tekshiradi —
  har bir antivirus turi (zararli/shubhali/toza/aniqlanmagan) alohida ko'rsatiladi, faylning SHA-256
  хэshi ko'rsatiladi (dalil sifatida saqlash uchun), va VirusTotal saytidagi to'liq hisobotga havola
  beriladi. Faylni ilova ichidan tanlash mumkin, yoki boshqa
  ilovadan (Telegram, fayl menejeri) to'g'ridan-to'g'ri "Ulashish" orqali yuborish mumkin. Bepul
  VirusTotal API kalit kerak (virustotal.com > Profil > API Key).
- **Havola:** SMS/Telegram orqali kelgan shubhali havolani (yoki QR kodni kamera bilan skanerlab) fishing/
  zararli sayt ekanini VirusTotal orqali tekshiradi (batafsil natija + VirusTotal saytiga havola bilan)
  — bir xil API kalit ishlatiladi.
- **Log:** server loglarini tahlil qilib, hujumchi IP'larni topadi (SQL in'eksiya, XSS, buyruq
  kiritish, Log4Shell, XXE, SSRF kabi hujum izlarini aniqlaydi).
- **Hisob:** telefon ekrani qulflanganmi (PIN/parol/barmoq izi) tekshiradi; qurilma "root" qilinganmi
  (tizim ustidan to'liq nazorat olinganmi) — buning ilovaning himoya kafolatlariga (masalan, Shifr
  bo'limiga) qanday ta'sir qilishi tushuntirilgan holda — tekshiradi; email manzilingiz avvalgi
  ma'lumot sizishlarida (data breach) chiqqan-chiqmaganini tekshiradi, ijtimoiy muhandislik/fishingga
  qarshi xavfsizlik maslahatlarini ko'rsatadi, parolingiz qanchalik mustahkamligini va taxminan qancha
  vaqtda buzilishi mumkinligini (telefon ichida, hech qayerga yubormasdan) baholaydi, va DNS kuzatuvi
  uchun bloklash ro'yxatini boshqarish imkonini beradi.
- **Chiquvchi DNS kuzatuvi (tajriba, Tuzoq bo'limida):** mobil internetda ham ishlaydi — telefon ichidagi
  biror dastur bloklash ro'yxatidagi domenga ulanishga urinsa, rad etadi va ogohlantiradi. Shubhali
  ko'rinadigan domen (brend taqlidi, g'alati kengaytma, tasodifiy nom, yoki lotin harflariga o'xshash
  boshqa alifbo belgilari bilan yasalgan "homograf" domen) uchrasa, avval VirusTotal orqali (fon
  rejimida) tekshiradi va faqat xavf **tasdiqlangandan** keyin (kamida 2 ta antivirus "malicious" deb
  belgilasa) bloklaydi — shunchaki g'alati nom uchun bloklamaydi. Boshqa barcha trafik odatdagidek
  ishlashda davom etadi.
- **Jurnal:** barcha hodisalar (darajasi bo'yicha — hammasi/ogohlantirish+/faqat xavfli — filtrlash
  mumkin), Telegram ogohlantirish sozlamasi, va hodisalarni PDF hisobot qilib saqlash/ulashish
  (hisobotda qurilma modeli va Android versiyasi ham ko'rsatiladi, dalil sifatida foydalanish uchun).
- **Shifr:** ikkovlashib kelishilgan parol asosida (yoki ilova ichida yaratilgan kuchli tasodifiy
  parol bilan) xabar matnini (yoki butun faylni — rasm, hujjat va h.k., 15MB gacha) AES-256 bilan
  shifrlaydi/deshifrlaydi — SMS, Telegram yoki boshqa joy orqali
  yuborishdan oldin. Faqat parolni biladigan tomon o'qiy oladi; parol noto'g'ri yoki matn/fayl
  o'zgartirilgan bo'lsa, deshifrlash buni aniq xato sifatida ko'rsatadi (hech qachon buzilgan
  matnni/faylni "to'g'ri" deb ko'rsatmaydi). Bu faqat mazmunni yashiradi — kim kimga yozgani (SMS
  orqali yuborilsa) operatorga baribir ko'rinishi mumkin; ovozli qo'ng'iroqni shifrlamaydi (buning
  uchun Signal kabi tayyor, tekshirilgan ilovalardan foydalanish tavsiya etiladi).

## APK olish
1. Fayllarni yangi GitHub repozitoriyga yuklang (`main` branch).
2. GitHub > Actions > "Build APK" ishga tushadi.
3. Tugagach, Artifacts ichidan `XakerOvchisi-APK` ni yuklab, o'rnating.
