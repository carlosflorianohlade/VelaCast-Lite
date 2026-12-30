#include "local.h"
#include <arpa/inet.h>
#include <errno.h>
#include <netdb.h>
#include <stdatomic.h>
#include <string.h>
#include <unistd.h>

static uint32_t host, mask, router;
static atomic_bool enabled;
static atomic_uint sender;
static unsigned steps;

bool network_open(uint32_t ip, int prefix, uint32_t gateway) {
    if (atomic_load(&enabled) || prefix < 8 || prefix > 30) return false;
    bool ok = (ip >> 24) == 10 ||
        ((ip >> 20) == 0xac1 && prefix >= 12) ||
        ((ip >> 16) == 0xc0a8 && prefix >= 16);
#if defined(LOOPBACK_TEST) && !defined(__ANDROID__)
    ok |= ip == 0x7f000001 && prefix == 8;
#endif
    if (!ok) return false;
    mask = UINT32_MAX << (32 - prefix);
    if ((ip & ~mask) == 0 || (ip & ~mask) == ~mask) return false;
    host = ip;
    router = gateway;
    atomic_store(&sender, 0);
    steps = 0;
    atomic_store(&enabled, true);
    return true;
}

void network_close(void) { atomic_store(&enabled, false); }

bool local_peer(uint32_t ip) {
    if (!atomic_load(&enabled)) return false;
    unsigned locked = atomic_load(&sender);
    if (locked && ip != locked) return false;
#if defined(LOOPBACK_TEST) && !defined(__ANDROID__)
    if (host == 0x7f000001) return ip == host;
#endif
    return (ip & mask) == (host & mask) && ip != router && ip != host &&
           (ip & ~mask) != 0 && (ip & ~mask) != ~mask;
}

static bool allowed(const struct sockaddr *a, socklen_t len) {
    return a && len >= sizeof(struct sockaddr_in) && a->sa_family == AF_INET &&
        local_peer(ntohl(((const struct sockaddr_in *)a)->sin_addr.s_addr));
}

extern int __real_bind(int, const struct sockaddr *, socklen_t);
int __wrap_bind(int fd, const struct sockaddr *a, socklen_t n) {
    if (!atomic_load(&enabled) || !a || a->sa_family != AF_INET || n < sizeof(struct sockaddr_in)) {
        errno = EAFNOSUPPORT;
        return -1;
    }
    struct sockaddr_in addr = *(const struct sockaddr_in *)a;
    addr.sin_addr.s_addr = htonl(host);
    return __real_bind(fd, (struct sockaddr *)&addr, sizeof(addr));
}

extern int __real_accept(int, struct sockaddr *, socklen_t *);
int __wrap_accept(int fd, struct sockaddr *a, socklen_t *n) {
    struct sockaddr_storage remote;
    socklen_t size = sizeof(remote);
    int s = __real_accept(fd, (struct sockaddr *)&remote, &size);
    if (s < 0) return s;
    if (!allowed((struct sockaddr *)&remote, size)) {
        close(s);
        errno = EACCES;
        return -1;
    }
    if (a && n) {
        memcpy(a, &remote, *n < size ? *n : size);
        *n = size;
    }
    return s;
}

int __wrap_connect(int fd, const struct sockaddr *a, socklen_t n) {
    (void)fd;
    (void)a;
    (void)n;
    errno = EACCES;
    return -1;
}

extern int __real_getaddrinfo(const char *, const char *, const struct addrinfo *, struct addrinfo **);
int __wrap_getaddrinfo(const char *node, const char *service, const struct addrinfo *hint, struct addrinfo **out) {
    struct addrinfo opts = {0};
    if (hint) opts = *hint;
    opts.ai_flags = AI_NUMERICHOST | AI_NUMERICSERV;
    opts.ai_family = AF_INET;
    return __real_getaddrinfo(node, service, &opts, out);
}

extern ssize_t __real_sendto(int, const void *, size_t, int, const struct sockaddr *, socklen_t);
ssize_t __wrap_sendto(int fd, const void *buf, size_t count, int flags, const struct sockaddr *a, socklen_t n) {
    // A null destination is a write to an already accepted stream.
    if (!atomic_load(&enabled) || (a && !allowed(a, n))) { errno = EACCES; return -1; }
    return __real_sendto(fd, buf, count, flags, a, n);
}

extern ssize_t __real_recvfrom(int, void *, size_t, int, struct sockaddr *, socklen_t *);
ssize_t __wrap_recvfrom(int fd, void *buf, size_t count, int flags, struct sockaddr *a, socklen_t *n) {
    struct sockaddr_storage remote = {0};
    socklen_t size = sizeof(remote);
    ssize_t r = __real_recvfrom(fd, buf, count, flags, (struct sockaddr *)&remote, &size);
    if (r < 0) return r;
    if (!atomic_load(&enabled) || (size && !allowed((struct sockaddr *)&remote, size))) {
        errno = EACCES;
        return -1;
    }
    if (a && n) {
        memcpy(a, &remote, *n < size ? *n : size);
        *n = size;
    }
    return r;
}

ssize_t __wrap___sendto_chk(int fd, const void *b, size_t n, size_t cap, int f, const struct sockaddr *a, socklen_t s) {
    if (n > cap) { errno = EOVERFLOW; return -1; }
    return __wrap_sendto(fd,b,n,f,a,s);
}
ssize_t __wrap___recvfrom_chk(int fd, void *b, size_t n, size_t cap, int f, struct sockaddr *a, socklen_t *s) {
    if (n > cap) { errno = EOVERFLOW; return -1; }
    return __wrap_recvfrom(fd,b,n,f,a,s);
}

// Called on the single control thread. Check existing connections too,
// including ones established before the PIN was requested.
bool luma_request(const unsigned char *remote, int length, const char *url) {
    if (!remote || length != 4) return false;
    uint32_t addr;
    memcpy(&addr, remote, sizeof(addr));
    addr = ntohl(addr);
    if (!local_peer(addr)) return false;
    if (!strcmp(url, "/pair-pin-start")) atomic_store(&sender, addr);
    if (!strcmp(url, "/pair-setup-pin"))
        return atomic_load(&sender) == addr && ++steps <= 9;
    return true;
}
