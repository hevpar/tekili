package chat.simplex.common.platform

/** Opens an .onion page in Tor Browser. Returns false when no browser that can open .onion pages is installed. */
expect fun tekiliOpenInTorBrowser(url: String): Boolean
