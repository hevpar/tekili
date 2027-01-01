#include "betel_v2.h"
#include <string.h>

static bool equal_id(BetelID a, BetelID b) {
    return memcmp(a.bytes, b.bytes, sizeof a.bytes) == 0;
}

static bool empty_id(BetelID id) {
    const BetelID empty = {{0}};
    return equal_id(id, empty);
}

static uint64_t read_be(const uint8_t *p, size_t count) {
    uint64_t value = 0;
    for (size_t i = 0; i < count; ++i) value = (value << 8) | p[i];
    return value;
}

static void write_be(uint8_t *p, size_t count, uint64_t value) {
    while (count > 0) { p[--count] = (uint8_t)value; value >>= 8; }
}

static bool valid_frames(const uint8_t *p, size_t length) {
    static const uint8_t frame_size[16] = {18,24,33,37,41,47,51,59,61,6,0,0,0,0,1,1};
    unsigned frames = 0;
    while (length > 0) {
        const unsigned n = frame_size[(*p >> 3) & 15];
        if ((*p & 0x83) || !n || n > length || ++frames > 400) return false;
        length -= n;
        p += n;
    }
    return true;
}

static bool valid(const BetelMessage *m) {
    if (m->type < BETEL_INVITE || m->type > BETEL_CANCEL || empty_id(m->session) ||
        !m->issued || m->issued > UINT32_MAX || m->length > BETEL_MAX_AUDIO) return false;
    if (m->type == BETEL_INVITE || m->type == BETEL_DECLINE || m->type == BETEL_CANCEL) {
        if (!empty_id(m->acceptance)) return false;
    } else if (empty_id(m->acceptance) || equal_id(m->session, m->acceptance)) return false;
    if (m->type == BETEL_AUDIO) {
        return m->sequence && m->flags <= 3 && (m->flags || m->length) &&
            (!m->length || (m->audio && valid_frames(m->audio, m->length)));
    }
    return !m->length && !m->flags && (m->type == BETEL_ACK ? m->sequence != 0 : m->sequence == 0);
}

bool betel_decode(const uint8_t *wire, size_t size, BetelMessage *out) {
    if (!wire || !out || size < BETEL_HEADER_BYTES || size > BETEL_HEADER_BYTES + BETEL_MAX_AUDIO ||
        memcmp(wire, "TFB2", 4) != 0) return false;
    BetelMessage m = {0};
    m.type = (BetelType)wire[4];
    m.flags = wire[5];
    memcpy(m.session.bytes, wire + 6, 16);
    memcpy(m.acceptance.bytes, wire + 22, 16);
    m.issued = read_be(wire + 38, 8);
    m.sequence = (uint32_t)read_be(wire + 46, 4);
    m.length = (size_t)read_be(wire + 50, 2);
    m.audio = wire + BETEL_HEADER_BYTES;
    if (size - BETEL_HEADER_BYTES != m.length || !valid(&m)) return false;
    *out = m;
    return true;
}

size_t betel_encode(const BetelMessage *m, uint8_t *out, size_t capacity) {
    if (!m || !out || !valid(m) || capacity < BETEL_HEADER_BYTES + m->length) return 0;
    memcpy(out, "TFB2", 4);
    out[4] = (uint8_t)m->type;
    out[5] = m->flags;
    memcpy(out + 6, m->session.bytes, 16);
    memcpy(out + 22, m->acceptance.bytes, 16);
    write_be(out + 38, 8, m->issued);
    write_be(out + 46, 4, m->sequence);
    write_be(out + 50, 2, m->length);
    if (m->length) memcpy(out + BETEL_HEADER_BYTES, m->audio, m->length);
    return BETEL_HEADER_BYTES + m->length;
}

void betel_stop(BetelSession *s) { memset(s, 0, sizeof *s); }

bool betel_check(BetelSession *s, const BetelContext *c) {
    if (!c->circuit_ready || !c->circuit_epoch || !c->foreground_unlocked ||
        !c->unix_seconds || c->unix_seconds > UINT32_MAX || c->monotonic_ms > UINT64_MAX - 600000 ||
        (s->phase != BETEL_IDLE && (s->owner.circuit_epoch != c->circuit_epoch ||
         s->owner.profile != c->profile || c->monotonic_ms < s->last_tick ||
         c->monotonic_ms >= s->deadline ||
         (s->transmitting && c->monotonic_ms - s->tx_start >= 60000) ||
         (s->receiving && c->monotonic_ms - s->rx_start >= 60000)))) {
        betel_stop(s);
        return false;
    }
    s->last_tick = c->monotonic_ms;
    return true;
}

static bool audio_step(BetelSession *s, const BetelContext *c, const BetelMessage *m, bool outgoing) {
    uint32_t *seq = outgoing ? &s->sent : &s->received;
    bool *burst = outgoing ? &s->transmitting : &s->receiving;
    uint64_t *since = outgoing ? &s->tx_start : &s->rx_start;
    bool start = (m->flags & 1) != 0;
    uint32_t ack = outgoing ? s->acknowledged : s->ack_sent;
    if (*seq == UINT32_MAX || m->sequence != *seq + 1 || *seq - ack >= 2 || start == *burst) return false;
    if (start) *since = c->monotonic_ms;
    *burst = !(m->flags & 2);
    *seq = m->sequence;
    return true;
}

bool betel_step(BetelSession *s, const BetelContext *c, const BetelMessage *m, bool outgoing,
                BetelReserve reserve, void *storage) {
    if (!betel_check(s, c) || !c->local_direct || c->profile <= 0 || c->contact <= 0 ||
        !valid(m) || m->issued > c->unix_seconds + 5 || c->unix_seconds >= m->issued + 90) return false;
    if (m->type == BETEL_INVITE) {
        if (s->phase != BETEL_IDLE || !reserve || !reserve(storage, c, m->session, m->issued + 90)) return false;
        s->owner = *c;
        s->session = m->session;
        s->phase = outgoing ? BETEL_CALLING : BETEL_RINGING;
        uint64_t remaining = m->issued + 90 - c->unix_seconds;
        s->deadline = c->monotonic_ms + 1000 * (remaining < 90 ? remaining : 90);
        return true;
    }
    if (s->phase == BETEL_IDLE || s->owner.contact != c->contact || !equal_id(s->session, m->session)) return false;
    if (m->type == BETEL_DECLINE || m->type == BETEL_CANCEL) {
        bool caller_action = (m->type == BETEL_CANCEL) == outgoing;
        bool pending = caller_action ? s->phase == BETEL_CALLING :
            s->phase == BETEL_RINGING || (m->type == BETEL_CANCEL && s->phase == BETEL_ACCEPTING);
        if (!pending || (m->type == BETEL_DECLINE && !empty_id(s->acceptance))) return false;
        betel_stop(s);
        return true;
    }
    if (m->type == BETEL_ACCEPT) {
        if (s->phase != (outgoing ? BETEL_RINGING : BETEL_CALLING) || !empty_id(s->acceptance)) return false;
        s->acceptance = m->acceptance;
        if (outgoing) s->phase = BETEL_ACCEPTING;
        return true;
    }
    if (!equal_id(s->acceptance, m->acceptance)) return false;
    if (m->type == BETEL_CONFIRM && s->phase == (outgoing ? BETEL_CALLING : BETEL_ACCEPTING)) {
        s->phase = BETEL_ACTIVE;
        s->deadline = c->monotonic_ms + 600000;
        return true;
    }
    if (m->type == BETEL_END) { betel_stop(s); return true; }
    if (s->phase != BETEL_ACTIVE) return false;
    if (m->type == BETEL_AUDIO) return audio_step(s, c, m, outgoing);
    if (m->type == BETEL_ACK) {
        uint32_t *ack = outgoing ? &s->ack_sent : &s->acknowledged;
        if (m->sequence <= *ack || m->sequence > (outgoing ? s->received : s->sent)) return false;
        *ack = m->sequence;
        return true;
    }
    return false;
}

bool betel_receive(BetelSession *session, const BetelContext *context, uint64_t item_seconds,
                   const uint8_t *wire, size_t size, BetelReserve reserve, void *storage,
                   BetelMessage *accepted) {
    BetelMessage message;
    if (!betel_check(session, context) || !item_seconds || item_seconds > UINT32_MAX ||
        item_seconds > context->unix_seconds + 5 || context->unix_seconds >= item_seconds + 90 ||
        !betel_decode(wire, size, &message) ||
        !betel_step(session, context, &message, false, reserve, storage)) return false;
    *accepted = message;
    return true;
}

size_t betel_compose(BetelSession *s, const BetelContext *context, BetelType type, const BetelID *fresh,
                     uint8_t flags, const uint8_t *audio, size_t length, BetelReserve reserve, void *storage,
                     uint8_t *out, size_t capacity) {
    if (!betel_check(s, context)) return 0;
    BetelMessage m = {.type = type, .session = s->session, .acceptance = s->acceptance,
                      .issued = context->unix_seconds, .flags = flags, .audio = audio, .length = length};
    if (type == BETEL_INVITE || type == BETEL_ACCEPT) {
        if (!fresh) return 0;
        if (type == BETEL_INVITE) m.session = *fresh;
        else m.acceptance = *fresh;
    } else if (fresh) return 0;
    if (type == BETEL_CANCEL || type == BETEL_DECLINE) memset(&m.acceptance, 0, sizeof m.acceptance);
    if (type == BETEL_AUDIO) m.sequence = s->sent + 1;
    if (type == BETEL_ACK) m.sequence = s->received;
    size_t size = betel_encode(&m, out, capacity);
    return size && betel_step(s, context, &m, true, reserve, storage) ? size : 0;
}
