# Têkilî iOS ve Android karşılaştırması

Android referansı `245cc5f154b10e0aeae1137b50e0a098d1851a57`, iOS tabanı `5c22d288002e9ca5ec983b2d3a9a90fb94772a8b`. Aşağıdaki eşleştirme kaynak incelemesine dayanır. Fiziksel iPhone, iPad ve Pixel üzerinde bu dal için sonuç bekleniyor.

| Kullanıcı işlemi | Android referansı | iOS uygulaması ve açık test |
|---|---|---|
| İlk açılış, tur, tema ve hareketi azaltma | TekiliIntroView, TekiliWelcome, TekiliCiwantiPanel, TekiliRundgang, TekiliBewegung | KilimIntro, KilimWelcome, OnboardingView ve ChatListView. İlk çizim, yön, büyük yazı ve yeniden açılış cihazda ölçülmeli. |
| Sohbet listesi, arama ve ilk adımlar | ChatListView, TekiliStart, TekiliPlus | ChatListView, NewChatMenuButton ve ChatModel gerçek sohbetleri kullanır. Filtre, yeni mesaj, boş liste ve profil geçişi bekliyor. |
| Kişi daveti ve QR | TekiliStart, Android tarayıcı ve paylaşım | NewChatView bağlantı oluşturur, paylaşır ve QR tarar. İki cihazın birbirini davet etmesi bekliyor. |
| Özel ve grup mesajları | ChatView, ComposeView, SimpleXAPI | ChatView, ComposeView, SimpleXAPI. İki yönlü teslimat, yeniden bağlanma ve çevrimdışı kuyruk testi bekliyor. |
| Dosya, fotoğraf ve sesli mesaj | ComposeView, Android dosya ve mikrofon sağlayıcıları | SwiftUI seçicileri, dosya aktarımı ve ses kaydı akışı mevcut. Gönderilen/alınan dosyanın içeriği ve ses oynatma karşılaştırılmalı. |
| Bêtêl | TekiliFunk.kt, TekiliFunk.android.kt | iOS çekirdek komut filtresi taşıma yolunu kapatıyor. Bas-konuş ve Android ile ses alışverişi eksik. |
| Profil, uygulama kilidi ve gizlilik | Kullanıcı profilleri, yerel doğrulama ve gizlilik ayarları | UserProfilesView, ContentView ve PrivacySettings. Kilitliyken bildirim, profil yalıtımı, soğuk açılış ve veri korunması bekliyor. |
| Tor bağlantısı ve köprüler | TorSettingsView, zorunlu Tor | TekiliTor ve embedded-tor.c başlangıç kapısı mevcut. Android köprü yapılandırması ve taşıyıcıları iOS'ta eksik. Devre kaybı ve doğrudan trafik cihazda ölçülmeli. |
| Bildirim ve arka plan | TekiliBackgroundSetup, TekiliHintergrund, Android pil muafiyeti | Kişisel imzalama reçetesi PlugIns içeren paketi reddediyor. Ayarlar artık bildirim servisi uzantısının varlığını okuyor. Uzantısız pakette APNs seçimi kapalı. Arka planda zamanlama ve teslimat ölçülmeli. |
| Dil, sistem tercihi, yön | TekiliSprache.kt | Uygulama içi on dil, kalıcı tercih, Kurmancî başlangıç ve geri dönüş, Soranî RTL. Eski UIKit pencereleri, önceden hesaplanan hata metinleri, sistem izin diyalogları ve iPad sunumları ayrıca kontrol edilmeli. |
| Yardım, destek, bağış ve hata raporu | TekiliHelp, TekiliSupportView, TekiliDonate, TekiliReportView, TekiliErrorLog | Kilîm destek kartı ve adres kopyalama mevcut. Hata raporu açıklaması, isteğe bağlı teknik önizleme ve 2.000 UTF-16 birim sınırı var. Android yapılandırmasındaki destek adresi boş olduğu için gönderim kapalıdır. |
| Kanallar | TekiliKanal | Yeni kanal yerel grup olarak oluşturulur. Android işareti, okuyucu rolü, tüm katılımlarda inceleme, üç sahip olunan kanal ve sahip dahil 250 kişilik sınır uygulanır. Son kontenjan, bağlantının kapanması, profil değişimi, aynı anda iki davet ve yeniden başlatma sonrası bekleyen katılımlar cihazda doğrulanmalı. |
| Güncelleme, arka plan yönlendirmesi, dış bağlantılar | TekiliNuvekirin, TekiliHersteller, TekiliBrowser | Kişisel imzalı IPA'nın güncellemesi yeniden imzalama yoluyla yapılır. Android APK güncelleyicisi ve üreticiye özel pil ekranları iOS'ta çalışmaz. Dış bağlantıların hedefi ve uygulamalar arası geçiş ayrıca denetlenmeli. |

## Bêtêl taşıması ve ses

Android sesli daveti kabul ederken aynı kişi, oturum aşaması ve yeniden davet aralığını denetler. Teklif ve yanıtta `tekili-funk:1` kullanır. Ses için `tf1|işaret|sıra|Base64` yüklerini çağrı ek bilgisi olarak şifreli mesajlaşma hattında taşır. Gönderim penceresi iki, parça sınırı 6.000 bayt ve gelen metin sınırı 12.000 karakterdir. Davet 90 saniye, konuşma basışı 60 saniye, boş oturum 10 dakika ile sınırlıdır. Android ses motoru 16 kHz mono, 20 ms çerçeve ve 15.850 bit/s AMR-WB kullanır.

iOS `src/Simplex/Chat/Mobile.hs` içindeki `tekiliTorCommand`, davet, teklif, yanıt ve ek bilgi komutlarını reddeder. Mevcut çekirdek ile yalnızca bir SwiftUI düğmesi veya mikrofon kaydı eklemek karşılıklı oturum kuramaz. Android'in beklediği çerçevelerin iki yönlü kodlanması ve çözülmesi henüz gösterilmedi. Apple'ın biçim tanımlayıcısı cihazın kodlayıcı sunduğunu kanıtlamaz. [Apple ses kodlayıcılarını sorgulama](https://developer.apple.com/documentation/audiotoolbox/1620452-hardware-codec-capabilities?language=objc)

## Çeviri denetimi

Ana uygulamanın Xcode kaynakları `ku ckb de en el fr it nl ca sv` dillerini içerir. Temel Kilîm anahtarları, Tor durumları ve kanal metinleri için on tablo oluşturuldu. Öncelik mevcut iOS çevirilerinindir. Yeni karşılıklar Android kaynak anahtarlarından, tek anlamlı İngilizce eşleşmelerinden ve mevcut iOS Yunanca çeviri kataloğundan alındı. Sayısal ve metinsel biçim argümanları iOS türüne göre eşleştirildi.

İngilizce kaynak envanterinde yer alıp yerel tabloda açık karşılığı bulunmayan anahtar sayıları aşağıdadır. Bu sayılar çeviri kalitesi veya cihazdaki ekran kapsamı ölçümü değildir. Simgeler, ürün adları ve biçim dizileri de envantere dahildir.

| Dil | Eksik açık karşılık |
|---|---:|
| ku | 0 |
| ckb | 0 |
| de | 0 |
| en | kaynak dili |
| el | 0 |
| fr | 0 |
| it | 0 |
| nl | 0 |
| ca | 0 |
| sv | 0 |

İki sayı anahtarı için on dilde tekil ve diğer çoğul biçimleri Xcode kaynaklarına eklendi. Sesli arama kısıtlaması ve Bêtêl'in kullanılamadığı uyarısı on tabloda da açıkça bulunur. Tablodaki eksik sayıları önceki İngilizce envanterine göre hesaplanmıştır.

## Bêtêl davetinin sınırı ve cihaz kanıtı

Android `TekiliFunk.start` ilk daveti `CallType(Audio, CallCapabilities(encryption=false))` ile gönderir. `Call.hs` içindeki `CallType` yalnızca `media` ve `capabilities` taşır. Bu ikili sıradan sesli çağrıda da geçerlidir. Çağrı kimliği kişiyi ve oturumu ilişkilendirebilir ancak protokol türünü bildirmez. İlk `tekili-funk:1` işareti davet kabul edildikten sonra teklifte görünür. Mevcut Android ile ilk daveti güvenle sınıflandırmak için iki uçta da kabulden önce doğrulanabilen bir protokol işareti gerekir. iOS çağrı filtresinde istisna açılmadı.

Pixel 9a, fiziksel cihazdaki `c2.android.amrwb.encoder` ve `c2.android.amrwb.decoder` ile bir saniyelik sentetik sinyali işledi. 16 kHz mono, 15.850 bit/s, 50 çerçeve, 32.000 bayt çözülmüş PCM ve 440 Hz ölçüldü. Kaydedilen kodlanmış test vektörü `apps/ios/Tests iOS/pixel9a-440hz.amrwb` dosyasındadır. SHA-256 değeri `6507ac193bb03ae7b45d6c75cc73e17c1c0650488f5841ea49021d6a49cbd27e`. iOS XCTest bu veriyi çözmeyi, aynı tonu kodlamayı ve bozuk çerçevelerin reddini sınar. Test kodu yalnızca test hedefine bağlıdır. Gerçek iPhone sonucu, mikrofon yaşam döngüsü, iki cihazlı konuşma ve Tor kesintisi ağ kaydı beklenmektedir.

## Cihaz ve ağ kanıtı

Windows Apple USB servisi bu incelemede sıfır cihaz döndürdü. Pixel 9a üzerinde yukarıdaki çevrimdışı ses deneyi gerçekleştirildi. Eski IPA'nın SHA-256 değeri tekrar okundu ve `7e8641db049fa76178593a4b45b909e4bc1f0c9b2bd37724c7bafdebd2c40551` ile eşleşti.

Bildirim sunucusu yetkisi kişisel profilden doğrulanmalıdır. Apple arka plan bildirimlerinin zamanında teslimini garanti etmez. [Apple yetki tablosu](https://developer.apple.com/help/account/reference/supported-capabilities-ios/) · [Arka plan teslimi](https://developer.apple.com/documentation/usernotifications/pushing-background-updates-to-your-app)

Tor testinde yalnızca yetkili test sunucuları kullanılmalı. Uygulama başlatma, mesaj ve dosya aktarımı sırasında gerçek kontrol bağlantısının devre durumu kaydedilmeli. Tor kaybı sırasında cihaz trafiği ile test sunucusu bağlantı kayıtları karşılaştırılmalı. SOCKS dinleyicisinin açık olması bu testi karşılamaz. Yeni sürüm için fiziksel cihaz ve ağ kaydı bekleniyor.

## Uygulama içi ses denemesi ve dil kapsamı

Ayarlar → Yardım → Bêtêl ses denemesi, mikrofon izniyle iki saniyeye kadar ses kaydeder ve aynı cihazda AMR-WB üzerinden oynatır. Ses bellekte tutulur. Ekrandan ayrılma, kilit, kesinti ve Tor hazırlık durumunun kaybı denemeyi durdurur. Android uyumlu ilk davet güvenli biçimde tanımlanamadığından bu ekran bir arama başlatmaz. Oturum kimliği, katılımcı, sıra, akış penceresi, çerçeve sınırları ve devre kaybı için ayrı testler bulunur.

Önceki envanterde açık kalan 2.135 dil ve anahtar eşleşmesi tamamlandı. Sayılar kaynakların kapsanmasını ölçer. Çeviri kalitesi, dil değişiminin kalıcılığı, Soranî yerleşimi ve iPad görünümü için ayrıca ekran testi gerekir.
