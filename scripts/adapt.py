"""Apply the Android policy to a build copy of the exact locked UxPlay archive."""
import pathlib
import tarfile

root = pathlib.Path("build/vendor/ux/lib")
with tarfile.open("build/downloads/ux.tar.gz") as archive:
    base = archive.getnames()[0].rstrip("/") + "/lib/"
    def adapt(name, replacements):
        original = archive.extractfile(base + name).read().decode()
        text = original
        for match, replacement in replacements:
            if text.count(match) != 1:
                raise RuntimeError(f"Unexpected upstream code in {name}")
            text = text.replace(match, replacement)
        output = root / name
        text = "/* Modified for VelaCast Lite (2026): see scripts/adapt.py and SECURITY.md. */\n" + text
        if output.read_text() != text:
            output.write_text(text)

    # Keep the stable receiver and use the upstream PIN/verification module
    # as a unit. The vendor archive is checked against sources.lock by fetch.
    with tarfile.open("build/downloads/upstream.tar.gz") as newer:
        prefix = newer.getnames()[0].rstrip("/") + "/lib/"
        for file in ("pairing.c", "pairing.h", "crypto.c", "crypto.h", "srp.c", "srp.h"):
            data = newer.extractfile(prefix + file).read()
            if (root / file).read_bytes() != data:
                (root / file).write_bytes(data)
        def pairing_handlers(text):
            start = "static void\nraop_handler_pairsetup_pin("
            end = "static void\nraop_handler_fpsetup("
            return text[text.index(start):text.index(end)]
        handlers = pairing_handlers(newer.extractfile(prefix + "raop_handlers.h").read().decode())
    original_handlers = pairing_handlers(archive.extractfile(base + "raop_handlers.h").read().decode())
    adapt("raop_handlers.h", [
        (original_handlers, handlers),
        ("conn->registration_pending = false;", "conn->pin_confirmed = false;"),
        ("conn->registration_pending = true;", "conn->pin_confirmed = luma_paired(raop->callbacks.cls);")
    ])
    adapt("raop.c", [
        ("struct raop_conn_s {", "struct raop_conn_s {\n    bool pin_confirmed;\n    bool pin_key_ok;\n    bool pair_verified;"),
        ('#include "raop_handlers.h"', '#include "local.h"\n#include "raop_handlers.h"'),
        ("#define MAX_HDR_FIELDS 20", """
    bool preauth_allowed =
        !strcmp(method, "OPTIONS") ||
        (!strcmp(method, "GET") && strstr(url, "/info") != NULL) ||
        (!strcmp(method, "POST") && (
            !strcmp(url, "/pair-pin-start") ||
            !strcmp(url, "/pair-setup-pin") ||
            !strcmp(url, "/pair-verify")));
    if (strcmp(protocol, "RTSP/1.0") ||
        (!strcmp(method, "POST") && !strcmp(url, "/pair-setup")) ||
        (!preauth_allowed && (!conn->pin_confirmed || !conn->pair_verified)) ||
        !luma_request(conn->remote, conn->remotelen, url)) {
        *response = http_response_create();
        http_response_init(*response, protocol, 403, "Forbidden");
        http_response_set_disconnect(*response, 1);
        http_response_finish(*response, NULL, 0);
        return;
    }
#define MAX_HDR_FIELDS 20"""),
        ("    httpd_stop(raop->httpd);", "    if (raop->httpd) httpd_stop(raop->httpd);")
    ])
    adapt("httpd.c", [
        ("""    if (fd == -1) {
        /* FIXME: Error happened */
        int sock_err = SOCKET_GET_ERROR();""",
         """    if (fd == -1) {
        /* FIXME: Error happened */
        int sock_err = SOCKET_GET_ERROR();
        if (sock_err == SOCKET_ERRORNAME(EACCES) || sock_err == SOCKET_ERRORNAME(EAGAIN) ||
            sock_err == SOCKET_ERRORNAME(EWOULDBLOCK) || sock_err == SOCKET_ERRORNAME(ECONNABORTED) ||
            sock_err == SOCKET_ERRORNAME(EINTR)) {
            return 0;
        }""")
    ])
    adapt("raop_rtp_mirror.c", [
        ("""            if (stream_fd == -1) {
                int sock_err = SOCKET_GET_ERROR();""",
         """            if (stream_fd == -1) {
                int sock_err = SOCKET_GET_ERROR();
                if (sock_err == SOCKET_ERRORNAME(EACCES) || sock_err == SOCKET_ERRORNAME(EAGAIN) ||
                    sock_err == SOCKET_ERRORNAME(EWOULDBLOCK) || sock_err == SOCKET_ERRORNAME(ECONNABORTED) ||
                    sock_err == SOCKET_ERRORNAME(EINTR)) {
                    continue;
                }"""),
        ("int payload_size = byteutils_get_int(packet, 0);",
         """int payload_size = byteutils_get_int(packet, 0);
            if (payload_size < 0 || payload_size > 2097152) break;""")
    ])
    adapt("http_request.c", [
        ("struct http_request_s {", "struct http_request_s {\n    size_t input_bytes;"),
        ("    int ret = llhttp_execute", """    if (datalen < 0 || (request->input_bytes += (size_t)datalen) > 524288) {
        request->parser.error = HPE_USER;
        request->parser.reason = "Control request too large";
        return HPE_USER;
    }
    int ret = llhttp_execute""")
    ])
