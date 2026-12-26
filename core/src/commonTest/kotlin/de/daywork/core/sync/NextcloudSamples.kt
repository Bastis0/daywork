package de.daywork.core.sync

/** PROPFIND answers shaped like Nextcloud's (prefix d:), and a generic one with a default namespace. */
object NextcloudSamples {
    const val EVENTS_DIR = """<?xml version="1.0"?>
<d:multistatus xmlns:d="DAV:" xmlns:s="http://sabredav.org/ns" xmlns:oc="http://owncloud.org/ns" xmlns:nc="http://nextcloud.org/ns">
 <d:response>
  <d:href>/remote.php/dav/files/daywork/DayWork/devices/Pixel-8_a3f2/events/</d:href>
  <d:propstat><d:prop><d:getetag>&quot;dir1&quot;</d:getetag><d:resourcetype><d:collection/></d:resourcetype></d:prop><d:status>HTTP/1.1 200 OK</d:status></d:propstat>
 </d:response>
 <d:response>
  <d:href>/remote.php/dav/files/daywork/DayWork/devices/Pixel-8_a3f2/events/2026-11-23.jsonl</d:href>
  <d:propstat><d:prop><d:getetag>&quot;abc123&quot;</d:getetag><d:resourcetype/></d:prop><d:status>HTTP/1.1 200 OK</d:status></d:propstat>
 </d:response>
 <d:response>
  <d:href>/remote.php/dav/files/daywork/DayWork/devices/Pixel-8_a3f2/events/2026-11-24.jsonl</d:href>
  <d:propstat><d:prop><d:getetag>&quot;def456&quot;</d:getetag><d:resourcetype/></d:prop><d:status>HTTP/1.1 200 OK</d:status></d:propstat>
 </d:response>
</d:multistatus>"""

    const val DEVICES_DIR = """<?xml version="1.0"?>
<multistatus xmlns="DAV:">
 <response><href>/dav/DayWork/devices/</href><propstat><prop><resourcetype><collection/></resourcetype></prop></propstat></response>
 <response><href>/dav/DayWork/devices/Pixel-8_a3f2/</href><propstat><prop><getetag>"e1"</getetag><resourcetype><collection/></resourcetype></prop></propstat></response>
 <response><href>/dav/DayWork/devices/Laptop%20Anna_0b1c/</href><propstat><prop><getetag>"e2"</getetag><resourcetype><collection /></resourcetype></prop></propstat></response>
</multistatus>"""
}
