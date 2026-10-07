package com.grant.freestreaminghub.data

import okhttp3.HttpUrl
import org.w3c.dom.Element
import java.io.InputStream
import javax.xml.parsers.DocumentBuilderFactory

/**
 * Parses a WebDAV 207 Multi-Status reply. The shape, with every element in the "DAV:" namespace
 * (servers pick their own prefix, d: or D: or none, so we match the namespace, not the prefix):
 *
 * ```
 * <multistatus>
 *   <response>
 *     <href>/video/Movies/Night%20of%20the%20Living%20Dead.mkv</href>
 *     <propstat>
 *       <prop><displayname>…</displayname><resourcetype/><getcontentlength>…</getcontentlength></prop>
 *       <status>HTTP/1.1 200 OK</status>
 *     </propstat>
 *     <propstat>…properties the server doesn't have, with a 404 status…</propstat>
 *   </response>
 *   …
 * </multistatus>
 * ```
 *
 * Uses the DOM parser from javax.xml, which both Android and the JVM unit tests have.
 */
internal object WebDavXml {
    private const val DAV = "DAV:"

    /** The entries in [body], minus the listed folder itself. [requestUrl] resolves the (relative) hrefs. */
    fun parseMultiStatus(body: InputStream, requestUrl: HttpUrl): List<WebDavEntry> {
        val document = newFactory().newDocumentBuilder().parse(body)
        // A login or error page can be valid XML too; only a multistatus root is a listing.
        val root = document.documentElement
        require(root.namespaceURI == DAV && root.localName == "multistatus") { "Expected a DAV multistatus, got <${root.tagName}>" }
        val responses = document.getElementsByTagNameNS(DAV, "response")
        // Compare decoded paths: servers differ in how they encode the folder's own href (%20 vs space).
        val self = requestUrl.decodedPath()
        return (0 until responses.length).mapNotNull { i ->
            (responses.item(i) as Element).toEntry(requestUrl)?.takeUnless { it.path == self }
        }
    }

    private fun Element.toEntry(requestUrl: HttpUrl): WebDavEntry? {
        val href = child("href")?.textContent?.trim().orEmpty()
        // href is usually an absolute path ("/dav/a%20b.mkv"), sometimes a full URL; resolve handles both.
        val url = requestUrl.resolve(href) ?: return null
        // Properties live in the propstat whose status is 200; others list what the server doesn't have.
        val prop = children("propstat")
            .firstOrNull { it.child("status")?.textContent?.contains(" 200 ") == true }
            ?.child("prop")
        val isFolder = prop?.child("resourcetype")?.child("collection") != null
        val name = prop?.child("displayname")?.textContent?.trim().takeUnless { it.isNullOrEmpty() }
            ?: url.pathSegments.lastOrNull { it.isNotEmpty() }
            ?: return null
        return WebDavEntry(
            url = url,
            path = url.decodedPath(),
            name = name,
            isFolder = isFolder,
            size = if (isFolder) null else prop?.child("getcontentlength")?.textContent?.trim()?.toLongOrNull(),
            contentType = prop?.child("getcontenttype")?.textContent?.trim()?.ifEmpty { null },
        )
    }

    /** "/video/Movies" for both /video/Movies/ and /video/Movies (pathSegments are already decoded). */
    private fun HttpUrl.decodedPath(): String = "/" + pathSegments.filter { it.isNotEmpty() }.joinToString("/")

    private fun Element.children(localName: String): List<Element> {
        val nodes = childNodes
        return (0 until nodes.length).mapNotNull { i ->
            (nodes.item(i) as? Element)?.takeIf { it.namespaceURI == DAV && it.localName == localName }
        }
    }

    private fun Element.child(localName: String): Element? = children(localName).firstOrNull()

    /**
     * A namespace-aware parser that won't load DTDs or external entities (XXE), since the XML comes
     * from a server. The JVM honours these features; Android's parser rejects some of them, but it
     * never fetches external entities anyway, so a feature it doesn't know is safe to skip.
     */
    private fun newFactory(): DocumentBuilderFactory = DocumentBuilderFactory.newInstance().apply {
        isNamespaceAware = true
        isExpandEntityReferences = false
        listOf(
            "http://apache.org/xml/features/disallow-doctype-decl" to true,
            "http://xml.org/sax/features/external-general-entities" to false,
            "http://xml.org/sax/features/external-parameter-entities" to false,
        ).forEach { (feature, on) -> runCatching { setFeature(feature, on) } }
    }
}
