#include "local.h"
#include <assert.h>
#include <arpa/inet.h>
#include <stdio.h>
#include <unistd.h>
#include <errno.h>
#include <netdb.h>

int main(void) {
    const unsigned host = 0xc0a80134, router = 0xc0a80101;
    assert(!network_open(0x7f000001,8,0));
    assert(!network_open(0xc0000201,24,0));
    assert(!network_open(host,8,0));
    assert(!network_open(host,31,0));
    assert(!network_open(0xac0f1234,12,0));
    assert(!network_open(0x0a001234,7,0));
    assert(network_open(host,24,router));
    assert(!local_peer(host));
    assert(!local_peer(router));
    assert(!local_peer(0xc0a80202));
    assert(!local_peer(0xc0a801ff));
    assert(!local_peer(0xc0a80100));
    assert(!local_peer(0xe00000fb));
    assert(!local_peer(0x08080808));
    assert(local_peer(host+1) && local_peer(host+2));
    unsigned a = htonl(host+1), b = htonl(host+2);
    assert(!luma_request((void*)&a,4,"/pair-setup-pin"));
    assert(luma_request((void*)&a,4,"/pair-pin-start"));
    assert(!luma_request((void*)&b,4,"/info"));
    assert(!local_peer(host+2) && local_peer(host+1));
    for (int i=0;i<9;i++) assert(luma_request((void*)&a,4,"/pair-setup-pin"));
    assert(!luma_request((void*)&a,4,"/pair-setup-pin"));
    struct sockaddr_in outside = { .sin_family=AF_INET, .sin_addr.s_addr=htonl(0xc0000201) };
    // Invalid descriptors: no test packet can leave this process.
    assert(sendto(-1,"x",1,0,(void*)&outside,sizeof(outside)) == -1 && errno == EACCES);
    assert(connect(-1,(void*)&outside,sizeof(outside)) == -1 && errno == EACCES);
    struct sockaddr_in6 v6 = { .sin6_family=AF_INET6 };
    assert(bind(-1,(void*)&v6,sizeof(v6)) == -1 && errno == EAFNOSUPPORT);
    struct addrinfo *res = NULL;
    assert(getaddrinfo("offline.invalid",NULL,NULL,&res) == EAI_NONAME);
    network_close();
    assert(!local_peer(host+1));
    assert(network_open(0xac101234,12,0));
    assert(local_peer(0xac1ffffe));
    assert(!local_peer(0xac200001));
    network_close();
    assert(network_open(0x0a160301,23,0));
    assert(local_peer(0x0a160201));
    assert(!local_peer(0x0a160401));
    puts("PASS  IPv4 policy, prefix boundaries, peer lock, pairing budget, DNS and egress");
}
