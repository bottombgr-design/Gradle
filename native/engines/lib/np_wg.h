#ifndef NP_WG_H
#define NP_WG_H

/* Return 1 if the socket was excluded from the VPN, 0 if not. */
typedef int (*np_protect_fn)(void *ctx, int fd);
/* level: 0 verbose, 1 error. msg is only valid during the call. */
typedef void (*np_log_fn)(void *ctx, int level, const char *msg);

#endif
