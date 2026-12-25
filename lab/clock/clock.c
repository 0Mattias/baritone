/* clock.c: one clock for a whole test, that can run faster than the real one. Loaded in front of the C library (LD_PRELOAD) of the server, the games,
 * the controller and the lab's own scripts, so all of them see the same time: a second of the test then takes 1/N of a real one, for everything that
 * waits, sleeps or looks at a clock. Nothing in Minecraft or in the build under test is changed. What doesn't get faster is the computer, so a tick has 1/N of the
 * time to be worked out.
 * LAB_CLOCK names a file of one page that everybody shares: the speed, and where the clock stood when it was last changed. Without it nothing changes.
 *     cc -O2 -shared -fPIC -o clock.so clock.c -ldl
 * lab_clock_set(speed) changes the speed for everybody, lab_clock_real() is the real time in seconds.
 * A game that can't keep up may slow the clock down for everybody, down to a quarter of the real one, and let it get faster again up to that
 * speed: lab_clock_pace(factor), which the lab's mod calls after each tick. So a tick is hardly ever late, however slow the computer is. */
#define _GNU_SOURCE
#include <dlfcn.h>
#include <errno.h>
#include <fcntl.h>
#include <linux/futex.h>
#include <poll.h>
#include <pthread.h>
#include <semaphore.h>
#include <signal.h>
#include <stdarg.h>
#include <stdatomic.h>
#include <stdint.h>
#include <stdlib.h>
#include <sys/epoll.h>
#include <sys/mman.h>
#include <sys/select.h>
#include <sys/socket.h>
#include <sys/syscall.h>
#include <sys/time.h>
#include <time.h>
#include <unistd.h>

typedef int64_t ns;
struct page { _Atomic uint32_t turn; uint32_t pad; ns real0, test0, wall; double speed, most; }; /* wall: from the test's steady clock to its time of day */
static struct page *page;
static int ready;

#define S 1000000000LL
#define REAL(name) ({ static __typeof__(&name) f; if (!f) f = (__typeof__(&name)) dlsym(RTLD_NEXT, #name); f; })
/* these came in two versions, and dlsym may hand out the old one */
#define NEWER(name) ({ static __typeof__(&name) f; if (!f) { f = (__typeof__(&name)) dlvsym(RTLD_NEXT, #name, "GLIBC_2.3.2"); if (!f) f = (__typeof__(&name)) dlsym(RTLD_NEXT, #name); } f; })

static ns of(const struct timespec *t) { return t->tv_sec * S + t->tv_nsec; }
static struct timespec to(ns n) { if (n < 0) n = 0; struct timespec t = {n / S, n % S}; return t; }
static ns real(clockid_t c) { struct timespec t; REAL(clock_gettime)(c, &t); return of(&t); }

static void start(void) {
    const char *p = getenv("LAB_CLOCK");
    if (p) {
        int fd = open(p, O_RDWR | O_CREAT | O_CLOEXEC, 0666);
        if (fd >= 0) {
            struct page *m = ftruncate(fd, 4096) ? MAP_FAILED : mmap(0, 4096, PROT_READ | PROT_WRITE, MAP_SHARED, fd, 0);
            close(fd);
            if (m != MAP_FAILED) {
                if (m->speed == 0) { m->real0 = m->test0 = real(CLOCK_MONOTONIC); m->wall = real(CLOCK_REALTIME) - m->real0; m->speed = m->most = 1; }
                page = m;
            }
        }
    }
    ready = 1;
}
__attribute__((constructor)) static void early(void) { if (!ready) start(); }
static int on(void) { if (!ready) start(); return page != 0; }

static ns now(double *speed) {
    uint32_t a; ns r, t; double s;
    do { while ((a = atomic_load(&page->turn)) & 1); r = page->real0; t = page->test0; s = page->speed; atomic_thread_fence(memory_order_acquire); } while (atomic_load(&page->turn) != a);
    if (speed) *speed = s;
    return t + (ns) ((real(CLOCK_MONOTONIC) - r) * s);
}
static double speed(void) { double s; now(&s); return s; }
static int steady(clockid_t c) { return c == CLOCK_MONOTONIC || c == CLOCK_MONOTONIC_RAW || c == CLOCK_MONOTONIC_COARSE || c == CLOCK_BOOTTIME; }
static int daytime(clockid_t c) { return c == CLOCK_REALTIME || c == CLOCK_REALTIME_COARSE; }

static void change(double most, double factor) { /* most 0: as it is. Several may want to at once, whoever makes the turn odd is the one */
    uint32_t a;
    do { while ((a = atomic_load(&page->turn)) & 1); } while (!atomic_compare_exchange_weak(&page->turn, &a, a + 1));
    ns r = real(CLOCK_MONOTONIC), t = page->test0 + (ns) ((r - page->real0) * page->speed);
    double s = page->speed * factor;
    if (most > 0) s = page->most = most;
    if (s > page->most) s = page->most;
    if (s < .25) s = .25;
    page->real0 = r; page->test0 = t; page->speed = s;
    atomic_store(&page->turn, a + 2);
}
void lab_clock_set(double s) { if (on()) change(s, 1); }
void lab_clock_pace(double factor) { if (on()) change(0, factor); }
void Java_labtool_Clock_pace(void *env, void *type, double factor) { lab_clock_pace(factor); }
double lab_clock_speed(void) { return on() ? speed() : 1; }
double lab_clock_real(void) { return real(CLOCK_MONOTONIC) / 1e9; }

/* ---- looking at the clock */
int clock_gettime(clockid_t c, struct timespec *t) {
    if (!on() || !(steady(c) || daytime(c))) return REAL(clock_gettime)(c, t);
    ns n = now(0); if (daytime(c)) n += page->wall;
    *t = to(n); return 0;
}
int gettimeofday(struct timeval *restrict t, void *restrict z) {
    if (!on()) return REAL(gettimeofday)(t, z);
    ns n = now(0) + page->wall; t->tv_sec = n / S; t->tv_usec = n % S / 1000; return 0;
}
time_t time(time_t *t) {
    if (!on()) return REAL(time)(t);
    time_t n = (now(0) + page->wall) / S; if (t) *t = n; return n;
}

/* ---- waiting. A moment on the test's clock becomes one on the real clock, a while becomes a shorter one */
static struct timespec less(const struct timespec *t) { return to((ns) (of(t) / speed())); }
static struct timespec until(clockid_t c, const struct timespec *t) { /* the real moment on clock c */
    double s; ns n = now(&s) + (daytime(c) ? page->wall : 0); ns left = of(t) - n; return to(real(c) + (left > 0 ? (ns) (left / s) : 0));
}
static clockid_t guess(const struct timespec *t) { return t->tv_sec > 1000000000 ? CLOCK_REALTIME : CLOCK_MONOTONIC; } /* no computer has been up for thirty years */
static int millis(int ms) { if (ms <= 0) return ms; double n = ms / speed(); return n < 1 ? 1 : (int) (n + .5); }

int nanosleep(const struct timespec *t, struct timespec *left) {
    if (!on()) return REAL(nanosleep)(t, left);
    struct timespec q = less(t); int r = REAL(nanosleep)(&q, left); if (r && left) *left = to((ns) (of(left) * speed())); return r;
}
int clock_nanosleep(clockid_t c, int flags, const struct timespec *t, struct timespec *left) {
    if (!on()) return REAL(clock_nanosleep)(c, flags, t, left);
    if (flags & TIMER_ABSTIME) { struct timespec q = until(c, t); return REAL(clock_nanosleep)(c, flags, &q, left); }
    struct timespec q = less(t); int r = REAL(clock_nanosleep)(c, flags, &q, left); if (r && left) *left = to((ns) (of(left) * speed())); return r;
}
int usleep(useconds_t u) { struct timespec t = to(u * 1000LL); return nanosleep(&t, 0); }
unsigned sleep(unsigned s) { struct timespec t = {s, 0}, l = {0, 0}; return nanosleep(&t, &l) ? l.tv_sec : 0; }
int pthread_cond_timedwait(pthread_cond_t *restrict c, pthread_mutex_t *restrict m, const struct timespec *restrict t) {
    if (!on()) return NEWER(pthread_cond_timedwait)(c, m, t);
    struct timespec q = until(guess(t), t); return NEWER(pthread_cond_timedwait)(c, m, &q);
}
int pthread_cond_clockwait(pthread_cond_t *restrict c, pthread_mutex_t *restrict m, clockid_t k, const struct timespec *restrict t) {
    if (!on()) return REAL(pthread_cond_clockwait)(c, m, k, t);
    struct timespec q = until(k, t); return REAL(pthread_cond_clockwait)(c, m, k, &q);
}
int sem_timedwait(sem_t *restrict s, const struct timespec *restrict t) {
    if (!on()) return REAL(sem_timedwait)(s, t);
    struct timespec q = until(CLOCK_REALTIME, t); return REAL(sem_timedwait)(s, &q);
}
int sem_clockwait(sem_t *restrict s, clockid_t k, const struct timespec *restrict t) {
    if (!on()) return REAL(sem_clockwait)(s, k, t);
    struct timespec q = until(k, t); return REAL(sem_clockwait)(s, k, &q);
}
int poll(struct pollfd *f, nfds_t n, int ms) { return REAL(poll)(f, n, on() ? millis(ms) : ms); }
int ppoll(struct pollfd *f, nfds_t n, const struct timespec *t, const sigset_t *m) {
    if (!on() || !t) return REAL(ppoll)(f, n, t, m);
    struct timespec q = less(t); return REAL(ppoll)(f, n, &q, m);
}
int epoll_wait(int e, struct epoll_event *v, int n, int ms) { return REAL(epoll_wait)(e, v, n, on() ? millis(ms) : ms); }
int epoll_pwait(int e, struct epoll_event *v, int n, int ms, const sigset_t *m) { return REAL(epoll_pwait)(e, v, n, on() ? millis(ms) : ms, m); }
int select(int n, fd_set *restrict r, fd_set *restrict w, fd_set *restrict x, struct timeval *restrict t) {
    if (!on() || !t) return REAL(select)(n, r, w, x, t);
    ns q = (ns) ((t->tv_sec * S + t->tv_usec * 1000LL) / speed()); struct timeval v = {q / S, q % S / 1000}; return REAL(select)(n, r, w, x, &v);
}
int setsockopt(int fd, int level, int name, const void *v, socklen_t n) { /* how long a read may take, set once: as the speed is then */
    if (on() && level == SOL_SOCKET && (name == SO_RCVTIMEO || name == SO_SNDTIMEO) && n == sizeof(struct timeval)) {
        const struct timeval *t = v; ns q = (ns) ((t->tv_sec * S + t->tv_usec * 1000LL) / speed()); struct timeval u = {q / S, q % S / 1000};
        if (q && !u.tv_sec && !u.tv_usec) u.tv_usec = 1;
        return REAL(setsockopt)(fd, level, name, &u, sizeof u);
    }
    return REAL(setsockopt)(fd, level, name, v, n);
}
/* Rust waits by asking the kernel itself */
long syscall(long number, ...) {
    va_list l; long a[6]; va_start(l, number); for (int i = 0; i < 6; i++) a[i] = va_arg(l, long); va_end(l);
    struct timespec q;
    if (number == SYS_futex && a[3] && on()) {
        int op = a[1] & FUTEX_CMD_MASK; const struct timespec *t = (const struct timespec *) a[3];
        if (op == FUTEX_WAIT) { q = less(t); a[3] = (long) &q; }
        else if (op == FUTEX_WAIT_BITSET) { q = until(a[1] & FUTEX_CLOCK_REALTIME ? CLOCK_REALTIME : CLOCK_MONOTONIC, t); a[3] = (long) &q; }
    }
    return REAL(syscall)(number, a[0], a[1], a[2], a[3], a[4], a[5]);
}
