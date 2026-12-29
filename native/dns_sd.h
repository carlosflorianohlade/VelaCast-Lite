#pragma once
/* Small in-memory TXT builder for UxPlay's dnssd.c. Registration itself
 * belongs to Android NsdManager. This adapter does no I/O. */
#include <stdint.h>
#include <string.h>
typedef void *DNSServiceRef;
typedef uint32_t DNSServiceFlags;
typedef int32_t DNSServiceErrorType;
typedef void (*DNSServiceRegisterReply)(DNSServiceRef, DNSServiceFlags, DNSServiceErrorType,
                                       const char *, const char *, const char *, void *);
typedef struct { uint8_t bytes[1024]; uint16_t length; int invalid; } TXTRecordRef;
static inline void TXTRecordCreate(TXTRecordRef *t, uint16_t n, void *b) {
    (void)n; (void)b; memset(t,0,sizeof(*t));
}
static inline void TXTRecordDeallocate(TXTRecordRef *t) { memset(t,0,sizeof(*t)); }
static inline uint16_t TXTRecordGetLength(const TXTRecordRef *t) { return t->invalid ? 0 : t->length; }
static inline const void *TXTRecordGetBytesPtr(const TXTRecordRef *t) { return t->bytes; }
static inline DNSServiceErrorType TXTRecordSetValue(TXTRecordRef *t, const char *key,
                                                    uint8_t count, const void *value) {
    size_t k=strlen(key), n=k+1+count;
    if (!k || n>255 || !value || t->invalid) { t->invalid=1; return -1; }
    for (size_t i=0; i<t->length;) {
        size_t size=1+t->bytes[i];
        if (size>k+1 && t->bytes[i+1+k]=='=' && !memcmp(t->bytes+i+1,key,k)) {
            memmove(t->bytes+i,t->bytes+i+size,t->length-i-size);
            t->length-=size;
            break;
        }
        i+=size;
    }
    if (t->length+1+n>sizeof(t->bytes)) { t->invalid=1; return -1; }
    uint8_t *p=t->bytes+t->length;
    p[0]=(uint8_t)n;
    memcpy(p+1,key,k);
    p[k+1]='=';
    memcpy(p+k+2,value,count);
    t->length+=n+1;
    return 0;
}
static inline DNSServiceErrorType DNSServiceRegister(DNSServiceRef *ref, DNSServiceFlags flags,
        uint32_t index, const char *name, const char *type, const char *domain, const char *host,
        uint16_t port, uint16_t size, const void *txt, DNSServiceRegisterReply callback, void *arg) {
    (void)flags; (void)index; (void)name; (void)type; (void)domain; (void)host;
    (void)port; (void)callback; (void)arg;
    *ref=(void *)txt;
    return size ? 0 : -1;
}
static inline void DNSServiceRefDeallocate(DNSServiceRef ref) { (void)ref; }
