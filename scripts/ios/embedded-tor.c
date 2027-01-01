/* Local wrapper around the public Tor embedding API. */
#define _DARWIN_C_SOURCE
#include <errno.h>
#include <poll.h>
#include <pthread.h>
#include <stdatomic.h>
#include <stdint.h>
#include <stdbool.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <sys/socket.h>
#include <time.h>
#include <unistd.h>
#include "feature/api/tor_api.h"

/* Zero means bootstrapping/disconnected; a negative port is terminal failure. */
static atomic_int socks_port;
static atomic_uint_fast64_t last_verified_ms;
static atomic_uint_fast64_t circuit_epoch;
static atomic_bool started;
static atomic_bool exited;
static tor_main_configuration_t *configuration;
static char *data_directory;
static int control_socket = -1;

static uint64_t current_ms(void) {
    struct timespec t;
    if (clock_gettime(CLOCK_MONOTONIC_RAW, &t) != 0) return 0;
    return (uint64_t)t.tv_sec * 1000 + (uint64_t)t.tv_nsec / 1000000;
}

int tekili_tor_port(void) {
    if (atomic_load(&exited)) return -1;
    int port = atomic_load(&socks_port);
    if (port <= 0) return port;
    uint64_t seen = atomic_load(&last_verified_ms), now = current_ms();
    return seen && now >= seen && now - seen < 3000 ? port : 0;
}

uint64_t tekili_tor_epoch(void) {
    return tekili_tor_port() > 0 ? atomic_load(&circuit_epoch) : 0;
}

static void *run_tor(void *unused) {
    (void)unused;
    tor_run_main(configuration);
    atomic_store(&exited, true);
    atomic_store(&socks_port, -1);
    tor_main_configuration_free(configuration);
    free(data_directory);
    return NULL;
}

/* Requests are serialized on this private owning socket. No TCP control
 * listener is exposed. GETINFO replies used here are ordinary 250 lines. */
static bool request(const char *command, char *reply, size_t capacity) {
    size_t sent = 0;
    size_t length = strlen(command);
    while (sent < length) {
        ssize_t count = send(control_socket, command + sent, length - sent, 0);
        if (count < 0 && errno == EINTR) continue;
        if (count <= 0) return false;
        sent += (size_t)count;
    }

    size_t used = 0;
    while (used + 1 < capacity) {
        struct pollfd fd = { .fd = control_socket, .events = POLLIN };
        int ready = poll(&fd, 1, 20000);
        if (ready < 0 && errno == EINTR) continue;
        if (ready <= 0 || !(fd.revents & POLLIN)) return false;
        ssize_t count = recv(control_socket, reply + used, capacity - used - 1, 0);
        if (count < 0 && errno == EINTR) continue;
        if (count <= 0) return false;
        used += (size_t)count;
        reply[used] = '\0';
        if (strstr(reply, "\r\n250 OK\r\n")) return true;
        if (strncmp(reply, "250", 3) != 0 && strstr(reply, "\r\n")) return false;
    }
    return false;
}

static int authenticated_loopback_port(const char *reply) {
    const char prefix[] = "250-net/listeners/socks=\"127.0.0.1:";
    if (strncmp(reply, prefix, sizeof(prefix) - 1) != 0) return -1;
    const char *number = reply + sizeof(prefix) - 1;
    char *end;
    long port = strtol(number, &end, 10);
    if (end == number || port <= 0 || port > 65535 ||
        strcmp(end, "\"\r\n250 OK\r\n") != 0) return -1;
    return (int)port;
}

static bool has_client_circuit(char *reply) {
    if (strncmp(reply, "250+circuit-status=\r\n", sizeof("250+circuit-status=\r\n") - 1)) return false;
    char *next = NULL;
    for (char *line = strtok_r(reply, "\r\n", &next); line; line = strtok_r(NULL, "\r\n", &next)) {
        size_t digits = strspn(line, "0123456789");
        if (!digits || strncmp(line + digits, " BUILT $", 8)) continue;
        const char *purpose = strstr(line, " PURPOSE=");
        if (!purpose) continue;
        purpose += sizeof(" PURPOSE=") - 1;
        if ((!strncmp(purpose, "GENERAL", 7) && (purpose[7] == ' ' || purpose[7] == '\0')) ||
            (!strncmp(purpose, "HS_CLIENT_REND", 14) && (purpose[14] == ' ' || purpose[14] == '\0'))) return true;
    }
    return false;
}

static void *monitor_tor(void *unused) {
    (void)unused;
    char reply[8192];
    static char circuits[256 * 1024];
    unsigned waiting = 0;
    while (!atomic_load(&exited)) {
        uint64_t observed = current_ms();
        if (!request("GETINFO status/bootstrap-phase\r\n", reply, sizeof(reply))) break;
        if (strstr(reply, "PROGRESS=100 ")) {
            if (!request("GETINFO net/listeners/socks\r\n", reply, sizeof(reply))) break;
            int port = authenticated_loopback_port(reply);
            if (port < 0) break;
            if (!request("GETINFO status/circuit-established\r\n", reply, sizeof(reply))) break;
            if (strcmp(reply, "250-status/circuit-established=1\r\n250 OK\r\n") == 0) {
                if (!request("GETINFO circuit-status\r\n", circuits, sizeof(circuits))) break;
                if (has_client_circuit(circuits)) {
                    if (tekili_tor_port() != port) atomic_fetch_add(&circuit_epoch, 1);
                    atomic_store(&last_verified_ms, observed);
                    if (!atomic_load(&exited)) atomic_store(&socks_port, port);
                    waiting = 0;
                } else {
                    atomic_store(&socks_port, 0);
                }
            } else {
                atomic_store(&socks_port, 0);
            }
        } else {
            atomic_store(&socks_port, 0);
        }
        if (atomic_load(&socks_port) == 0 && ++waiting >= 180) break;
        sleep(1);
    }
    atomic_store(&socks_port, -1);
    close(control_socket); /* ownership ends; Tor shuts down */
    return NULL;
}

int tekili_tor_start(const char *directory) {
    bool expected = false;
    if (!atomic_compare_exchange_strong(&started, &expected, true)) return -1;
    data_directory = strdup(directory);
    configuration = tor_main_configuration_new();
    if (!data_directory || !configuration) goto failure;
    /* Tor retains argv until its main loop exits. Store it statically. */
    static char *arguments[] = {
        "tor", "--ignore-missing-torrc", "-f", "/dev/null",
        "--DataDirectory", NULL,
        "--SocksPort", "127.0.0.1:auto IsolateSOCKSAuth",
        "--SafeSocks", "1", "--ClientOnly", "1",
        "--ControlPort", "0", "--HTTPTunnelPort", "0",
        "--DNSPort", "0", "--TransPort", "0",
        "--AvoidDiskWrites", "1", "--SafeLogging", "1",
        "--Log", "warn stdout", NULL
    };
    arguments[5] = data_directory;
    if (tor_main_configuration_set_command_line(configuration,
            (int)(sizeof(arguments) / sizeof(arguments[0]) - 1), arguments)) goto failure;
    control_socket = tor_main_configuration_setup_control_socket(configuration);
    if (control_socket < 0) goto failure;
    int no_signal = 1;
    if (setsockopt(control_socket, SOL_SOCKET, SO_NOSIGPIPE,
                   &no_signal, sizeof(no_signal)) != 0) goto failure;
    pthread_t tor_thread, control_thread;
    if (pthread_create(&tor_thread, NULL, run_tor, NULL) != 0) goto failure;
    pthread_detach(tor_thread);
    if (pthread_create(&control_thread, NULL, monitor_tor, NULL) != 0) {
        close(control_socket);
        atomic_store(&socks_port, -1);
        return -1;
    }
    pthread_detach(control_thread);
    return 0;

failure:
    if (control_socket >= 0) close(control_socket);
    if (configuration) tor_main_configuration_free(configuration);
    free(data_directory);
    atomic_store(&socks_port, -1);
    return -1;
}
