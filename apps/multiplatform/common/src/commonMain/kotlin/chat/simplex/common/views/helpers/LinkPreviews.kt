package chat.simplex.common.views.helpers

import androidx.compose.desktop.ui.tooling.preview.Preview
import androidx.compose.foundation.*
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.material.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.layoutId
import dev.icerock.moko.resources.compose.painterResource
import dev.icerock.moko.resources.compose.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import chat.simplex.common.model.ChatController.appPrefs
import chat.simplex.common.model.LinkPreview
import chat.simplex.common.platform.*
import chat.simplex.common.ui.theme.*
import chat.simplex.common.views.chat.chatViewScrollState
import chat.simplex.common.views.chat.item.CHAT_IMAGE_LAYOUT_ID
import chat.simplex.common.views.chat.item.imageViewFullWidth
import chat.simplex.res.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.jsoup.Jsoup
import java.net.Authenticator
import java.net.InetSocketAddress
import java.net.PasswordAuthentication
import java.net.Proxy
import java.net.URL
import java.util.UUID
import java.util.concurrent.TimeUnit

private const val OG_SELECT_QUERY = "meta[property^=og:]"
private const val ICON_SELECT_QUERY = "link[rel^=icon],link[rel^=apple-touch-icon],link[rel^=shortcut icon]"
private val IMAGE_SUFFIXES = listOf(".jpg", ".png", ".ico", ".webp", ".gif")

// Authenticator.setDefault is process-global. The mutex serializes preview fetches
// so concurrent calls cannot clobber each other's authenticator.
private val previewMutex = Mutex()

private const val PREVIEW_MAX_HTML = 1_500_000L
private const val PREVIEW_MAX_IMAGE = 8_000_000L

/**
 * Têkilî: the preview is fetched exclusively over the embedded Tor (SOCKS on 127.0.0.1).
 * The target host is passed to the proxy unresolved (OkHttp with SOCKS: createUnresolved), no local DNS lookup.
 * If Tor is not running, there is no preview.
 */
suspend fun getLinkPreview(url: String): LinkPreview? {
  if (!TekiliTor.isConnected) return null
  return withContext(Dispatchers.IO) {
    previewMutex.withLock {
      val socksHost = "127.0.0.1"
      val socksPort = TekiliTor.socksPort.value
      try {
        val u = kotlin.runCatching { URL(url) }.getOrNull() ?: return@withLock null
        if (u.protocol != "https" && u.protocol != "http") return@withLock null
        // Random SOCKS credentials per preview: own Tor circuit (IsolateSOCKSAuth)
        val authUser = UUID.randomUUID().toString()
        val authPass = UUID.randomUUID().toString()
        Authenticator.setDefault(object : Authenticator() {
          override fun getPasswordAuthentication(): PasswordAuthentication? =
            if (requestingHost == socksHost && requestingPort == socksPort) PasswordAuthentication(authUser, authPass.toCharArray()) else null
        })
        val client = OkHttpClient.Builder()
          .proxy(Proxy(Proxy.Type.SOCKS, InetSocketAddress.createUnresolved(socksHost, socksPort)))
          .connectTimeout(25, TimeUnit.SECONDS)
          .readTimeout(25, TimeUnit.SECONDS)
          .followRedirects(true)
          .followSslRedirects(true)
          .build()
        fun fetch(target: String, maxBytes: Long, userAgent: String? = null): ByteArray? {
          val rb = Request.Builder().url(target)
          if (userAgent != null) rb.header("User-Agent", userAgent)
          client.newCall(rb.build()).execute().use { resp ->
            if (!resp.isSuccessful) return null
            val body = resp.body ?: return null
            val out = java.io.ByteArrayOutputStream()
            val buf = ByteArray(16 * 1024)
            body.byteStream().use { inp ->
              while (true) {
                val n = inp.read(buf); if (n < 0) break
                out.write(buf, 0, n)
                if (out.size() > maxBytes) return null
              }
            }
            return out.toByteArray()
          }
        }
        val title: String?
        var imageUri: String? = when {
          IMAGE_SUFFIXES.any { u.path.lowercase().endsWith(it) } -> {
            title = u.path.substringAfterLast("/")
            url
          }
          else -> {
            val ua = if (url.lowercase().startsWith("https://x.com/"))
              "Mozilla/5.0 (Macintosh; Intel Mac OS X 10_11_1) AppleWebKit/601.2.4 (KHTML, like Gecko) Version/9.0.1 Safari/601.2.4 facebookexternalhit/1.1 Facebot Twitterbot/1.0"
            else null
            val html = fetch(url, PREVIEW_MAX_HTML, ua) ?: return@withLock null
            val doc = Jsoup.parse(String(html, Charsets.UTF_8), url)
            val ogTags = doc.select(OG_SELECT_QUERY)
            title = ogTags.firstOrNull { it.attr("property") == "og:title" }?.attr("content") ?: doc.title()
            ogTags.firstOrNull { it.attr("property") == "og:image" }?.attr("content")
              ?: doc.select(ICON_SELECT_QUERY).firstOrNull { it.attr("rel").contains("icon") }?.attr("href")
          }
        }
        if (imageUri != null) {
          imageUri = normalizeImageUri(u, imageUri)
          try {
            val bytes = fetch(imageUri, PREVIEW_MAX_IMAGE)
            if (bytes != null) {
              val image = resizeImageToStrSize(bytes.inputStream().use(::loadImageBitmap), maxDataSize = 14000)
              if (title != null) {
                return@withLock LinkPreview(url, title, description = "", image)
              }
            }
          } catch (e: Exception) {
            Log.e(TAG, "link preview image failed: ${e.javaClass.simpleName}")
          }
        }
        return@withLock null
      } catch (e: Exception) {
        Log.e(TAG, "link preview failed: ${e.javaClass.simpleName}")
        return@withLock null
      } finally {
        Authenticator.setDefault(null)
      }
    }
  }
}

@Composable
fun ComposeLinkView(linkPreview: LinkPreview?, cancelPreview: () -> Unit, cancelEnabled: Boolean) {
  val sentColor = MaterialTheme.appColors.sentMessage
  Row(
    Modifier.fillMaxWidth().padding(top = 8.dp).background(sentColor),
    verticalAlignment = Alignment.CenterVertically
  ) {
    if (linkPreview == null) {
      Box(
        Modifier.fillMaxWidth().weight(1f).height(60.dp).padding(start = 16.dp),
        contentAlignment = Alignment.CenterStart
      ) {
        CircularProgressIndicator(
          Modifier.size(16.dp),
          color = MaterialTheme.colors.secondary,
          strokeWidth = 2.dp
        )
      }
    } else {
      val imageBitmap = base64ToBitmap(linkPreview.image)
      Image(
        imageBitmap,
        stringResource(MR.strings.image_descr_link_preview),
        modifier = Modifier.padding(start = 12.dp).width(80.dp).height(60.dp)
      )
      Column(
        Modifier.fillMaxWidth().weight(1F).padding(start = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(4.dp)
      ) {
        Text(linkPreview.title, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(
          linkPreview.uri, maxLines = 1, overflow = TextOverflow.Ellipsis,
          color = MaterialTheme.colors.secondary,
          fontSize = 12.sp
        )
      }
    }
    if (cancelEnabled) {
      IconButton(onClick = cancelPreview, modifier = Modifier.padding(0.dp)) {
        Icon(
          painterResource(MR.images.ic_close),
          contentDescription = stringResource(MR.strings.icon_descr_cancel_link_preview),
          tint = MaterialTheme.colors.primary,
          modifier = Modifier.padding(10.dp)
        )
      }
    }
  }
}

@Composable
fun ChatItemLinkView(linkPreview: LinkPreview, showMenu: State<Boolean>, onLongClick: () -> Unit) {
  val image = remember(linkPreview.image) { base64ToBitmap(linkPreview.image) }
  Column(
    Modifier
    .layoutId(CHAT_IMAGE_LAYOUT_ID)
    .width(if (image.width * 0.97 <= image.height) imageViewFullWidth() * 0.75f else DEFAULT_MAX_IMAGE_WIDTH)
  ) {
    val blurred = remember { mutableStateOf(appPrefs.privacyMediaBlurRadius.get() > 0) }
    Image(
      image,
      stringResource(MR.strings.image_descr_link_preview),
      modifier = Modifier
        .fillMaxWidth()
        .desktopModifyBlurredState(blurred, showMenu)
        .privacyBlur(true, image, blurred, chatViewScrollState.collectAsState(), onLongClick = onLongClick),
      contentScale = ContentScale.FillWidth,
    )
    Column(Modifier.padding(top = 6.dp).padding(horizontal = 12.dp)) {
      Text(linkPreview.title, maxLines = 3, overflow = TextOverflow.Ellipsis, lineHeight = 22.sp, modifier = Modifier.padding(bottom = 4.dp))
      if (linkPreview.description != "") {
        Text(linkPreview.description, maxLines = 12, overflow = TextOverflow.Ellipsis, fontSize = 14.sp, lineHeight = 20.sp)
      }
      Text(linkPreview.uri, maxLines = 1, overflow = TextOverflow.Ellipsis, fontSize = 12.sp, color = MaterialTheme.colors.secondary)
    }
  }
}

private fun normalizeImageUri(u: URL, imageUri: String) = when {
  !imageUri.lowercase().startsWith("http") -> {
    "${u.protocol}://${u.host}" +
        if (imageUri.startsWith("/"))
          imageUri
        else
        // When an icon is used as an image with relative href path like: site=site.com, <link rel="icon" href="icon.png">
          if (u.path.endsWith("/")) u.path + imageUri
          else u.path.substringBeforeLast("/") + "/$imageUri"
  }
  else -> imageUri
}

/*fun normalizeImageUriTest() {
  val expect = mapOf<Pair<URL, String>, String>(
    URL("https://example.com") to "icon.png" to "https://example.com/icon.png",
    URL("https://example.com/") to "icon.png" to "https://example.com/icon.png",
    URL("https://example.com/") to "/icon.png" to "https://example.com/icon.png",
    URL("https://example.com") to "assets/images/favicon.png" to "https://example.com/assets/images/favicon.png",
    URL("https://example.com/") to "assets/images/favicon.png" to "https://example.com/assets/images/favicon.png",
    URL("https://example.com/dir") to "/favicon.png" to "https://example.com/favicon.png",
    URL("https://example.com/dir/") to "favicon.png" to "https://example.com/dir/favicon.png",
    URL("https://example.com/dir/") to "/favicon.png" to "https://example.com/favicon.png",
    URL("https://example.com/dir/page") to "favicon.png" to "https://example.com/dir/favicon.png",
    URL("https://example.com/abcde.gif") to "https://example.com/abcde.gif" to "https://example.com/abcde.gif",
    URL("https://example.com/abcde.gif?a=b") to "https://example.com/abcde.gif?a=b" to "https://example.com/abcde.gif?a=b",
  )
  expect.forEach {
    Log.d(TAG, "Image URI ${normalizeImageUri(it.key.first, it.key.second)} == ${normalizeImageUri(it.key.first, it.key.second) == it.value}")
  }
}*/

@Preview/*(
  uiMode = Configuration.UI_MODE_NIGHT_YES,
  showBackground = true,
  name = "ChatItemLinkView (Dark Mode)"
)*/
@Composable
fun PreviewChatItemLinkView() {
  SimpleXTheme {
    ChatItemLinkView(LinkPreview.sampleData, remember { mutableStateOf(false) }) {}
  }
}

@Preview/*(
  uiMode = Configuration.UI_MODE_NIGHT_YES,
  showBackground = true,
  name = "ComposeLinkView (Dark Mode)"
)*/
@Composable
fun PreviewComposeLinkView() {
  SimpleXTheme {
    ComposeLinkView(LinkPreview.sampleData, cancelPreview = { -> }, true)
  }
}

@Preview
@Composable
fun PreviewComposeLinkViewLoading() {
  SimpleXTheme {
    ComposeLinkView(null, cancelPreview = { -> }, true)
  }
}
