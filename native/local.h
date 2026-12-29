#pragma once
#include <stdint.h>
#include <stdbool.h>
// IPv4 values in host byte order. Set before creating any receiver thread.
bool network_open(uint32_t ip, int prefix, uint32_t gateway);
bool local_peer(uint32_t ip);
void network_close(void);
bool luma_request(const unsigned char *remote, int length, const char *url);
bool luma_paired(void *receiver);
