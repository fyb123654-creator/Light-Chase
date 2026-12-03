const assert = require('node:assert/strict');
const { createHash } = require('node:crypto');
const { readFileSync } = require('node:fs');
const { join } = require('node:path');

const read = (name) => JSON.parse(readFileSync(join(__dirname, name), 'utf8'));
const exact = (object, keys) => assert.deepEqual(Object.keys(object).sort(), keys.split(' ').sort());
const draft = read('map-draft.json');
const rules = read('rules.json');
const room = read('room-running.json').body;
const vectors = read('geometry-cases.json');

const pointMm = ({ xMm, yMm }) => ({ xMm, yMm });
const byId = (left, right) => left.id < right.id ? -1 : left.id > right.id ? 1 : 0;
const canonical = {
    schemaVersion: draft.schemaVersion,
    referenceId: draft.referenceId,
    boundary: draft.boundary.map(pointMm),
    walls: [...draft.walls].sort(byId).map(({ id, a, b, doors }) => ({
        id, a: pointMm(a), b: pointMm(b),
        doors: [...doors].sort((left, right) => left.startMm - right.startMm)
            .map(({ id, startMm, endMm }) => ({ id, startMm, endMm })),
    })),
    starts: ['POLICE', 'THIEF'].map(role => ({
        role, point: pointMm(draft.starts.find(start => start.role === role).point),
    })),
    materials: [...draft.materials].sort(byId).map(({ id, pickup, delivery }) => ({
        id, pickup: pointMm(pickup), delivery: pointMm(delivery),
    })),
    exits: [...draft.exits].sort(byId).map(({ id, point }) => ({ id, point: pointMm(point) })),
};
const hash = createHash('sha256').update(JSON.stringify(canonical), 'utf8').digest('hex');
assert.equal(hash, '390d54b45cd2e7de0c081494210b8b90a6649a26d90d0919a734edb28fdf5f1b');
assert.equal(room.fieldMap.mapHash, hash);
assert.deepEqual(room.fieldMap.map, canonical);
assert.deepEqual(room.fieldRules, rules);
assert.equal(read('submit-map.json').body.baseFieldRevision + 1, room.fieldRevision);
assert.deepEqual(read('submit-map.json').body.draft, draft);

const eps = 1e-6;
const dist = (first, second) => Math.hypot(second.x - first.x, second.y - first.y);
const toMeters = ({ xMm, yMm }) => ({ x: xMm / 1000, y: yMm / 1000 });
const addBand = (wallId, start, unit, from, to) => ({
    wallId,
    a: { x: start.x + from * unit.x, y: start.y + from * unit.y },
    b: { x: start.x + to * unit.x, y: start.y + to * unit.y },
    halfWidthM: rules.wallThicknessMm / 2000,
});
const bands = canonical.walls.flatMap((wall) => {
    const first = toMeters(wall.a);
    const second = toMeters(wall.b);
    const length = dist(first, second);
    const unit = { x: (second.x - first.x) / length, y: (second.y - first.y) / length };
    let from = 0;
    const solid = wall.doors.map((gap) => {
        const band = addBand(wall.id, first, unit, from, gap.startMm / 1000);
        from = gap.endMm / 1000;
        return band;
    });
    solid.push(addBand(wall.id, first, unit, from, length));
    return solid;
});
assert.deepEqual(bands, room.fieldMap.geometry.wallBands);

const local = (band, point) => {
    const length = dist(band.a, band.b);
    const unitX = (band.b.x - band.a.x) / length;
    const unitY = (band.b.y - band.a.y) / length;
    const deltaX = point.x - band.a.x;
    const deltaY = point.y - band.a.y;
    return [deltaX * unitX + deltaY * unitY, -deltaX * unitY + deltaY * unitX];
};

function hits(band, from, to) {
    const start = local(band, from);
    const end = local(band, to);
    const low = [0, -band.halfWidthM];
    const high = [dist(band.a, band.b), band.halfWidthM];
    let enter = 0;
    let leave = 1;
    for (const axis of [0, 1]) {
        const delta = end[axis] - start[axis];
        if (Math.abs(delta) <= eps) {
            if (start[axis] < low[axis] - eps || start[axis] > high[axis] + eps) return false;
        } else {
            const atLow = (low[axis] - eps - start[axis]) / delta;
            const atHigh = (high[axis] + eps - start[axis]) / delta;
            enter = Math.max(enter, Math.min(atLow, atHigh));
            leave = Math.min(leave, Math.max(atLow, atHigh));
            if (enter > leave) return false;
        }
    }
    return true;
}

const blocked = (from, to) => bands.some(band => hits(band, from, to));
const polygon = draft.boundary.map(toMeters);
function inBounds(point) {
    let inside = false;
    for (let index = 0; index < polygon.length; index++) {
        const first = polygon[index];
        const second = polygon[(index + 1) % polygon.length];
        const cross = (point.x - first.x) * (second.y - first.y)
            - (point.y - first.y) * (second.x - first.x);
        if (Math.abs(cross) < eps && dist(first, point) + dist(point, second) <= dist(first, second) + eps) return true;
        if ((first.y > point.y) !== (second.y > point.y)
            && point.x < first.x + (second.x - first.x) * (point.y - first.y) / (second.y - first.y)) {
            inside = !inside;
        }
    }
    return inside;
}
const classify = (point) => !inBounds(point) ? 'OUT_OF_BOUNDS' : blocked(point, point) ? 'IN_WALL' : 'VALID';

for (const { point, status, label } of vectors.points) assert.equal(classify(point), status, label);
for (const sample of vectors.beamCases) {
    const { police, thief, aimRad, label } = sample;
    const aimDelta = Math.atan2(thief.y - police.y, thief.x - police.x) - aimRad;
    const angle = Math.abs(Math.atan2(Math.sin(aimDelta), Math.cos(aimDelta)));
    const hasWall = blocked(police, thief);
    const eligible = !hasWall && dist(police, thief) <= rules.beamRangeM && angle <= rules.beamHalfAngleRad;
    assert.equal(classify(police), 'VALID', label);
    assert.equal(classify(thief), 'VALID', label);
    assert.equal(hasWall, sample.blocked, label);
    assert.equal(eligible, sample.eligibleToMark, label);
    assert.equal(dist(police, thief) <= rules.observationRangeM, sample.policeBlip, label);
}
for (const { thief, target, eligible, label } of vectors.interactionCases) {
    assert.equal(dist(thief, target) <= rules.interactionRangeM && !blocked(thief, target), eligible, label);
}

const types = {
    'submit-map.json': 'SUBMIT_FIELD_MAP',
    'pose-police.json': 'FIELD_POSE',
    'pose-lost.json': 'FIELD_POSE',
    'intent-held.json': 'FIELD_INTENT',
    'room-running.json': 'ROOM_STATE',
    'snapshot-police-wall.json': 'FIELD_SNAPSHOT',
    'snapshot-thief-wall.json': 'FIELD_SNAPSHOT',
    'snapshot-thief-no-blip.json': 'FIELD_SNAPSHOT',
    'game-over-timeout.json': 'GAME_OVER',
};
const roomTypes = new Set(['SUBMIT_FIELD_MAP', 'ROOM_STATE']);
for (const [file, type] of Object.entries(types)) {
    const frame = read(file);
    exact(frame, 'v type seq requestId matchId body');
    assert.equal(frame.v, 3, file);
    assert.equal(frame.type, type, file);
    assert.ok(Number.isSafeInteger(frame.seq) && frame.seq > 0, file);
    assert.equal(frame.matchId, roomTypes.has(type) ? null : room.matchId, file);
    assert.equal(frame.requestId !== null, type === 'SUBMIT_FIELD_MAP', file);
    if (type === 'FIELD_SNAPSHOT') {
        exact(frame.body, 'serverTimeMs ackIntentSeq view');
        const { view } = frame.body;
        exact(view, 'matchId tick fieldRevision mapHash role remainingTicks marks deliveredCount exitsOpen self policeBlip beam origins thief');
        assert.equal(view.matchId, room.matchId, file);
        assert.equal(view.fieldRevision, room.fieldRevision, file);
        assert.equal(view.mapHash, hash, file);
        assert.equal(view.tick + view.remainingTicks, rules.durationTicks, file);
        if (view.role === 'POLICE') {
            assert.equal(view.policeBlip, null, file);
            assert.equal(view.thief, null, file);
            assert.ok(view.beam, file);
        } else {
            assert.equal(view.beam, null, file);
            assert.equal(view.self.aimRad, null, file);
            assert.ok(view.thief, file);
        }
    }
}
assert.equal(read('snapshot-police-wall.json').body.view.beam.progressTicks, 0);
assert.deepEqual(read('snapshot-thief-wall.json').body.view.policeBlip.position, { x: -2, y: 4 });
assert.equal(read('snapshot-thief-no-blip.json').body.view.policeBlip, null);
const lost = read('pose-lost.json').body;
assert.equal(lost.tracking, false);
for (const field of ['position', 'positionAgeMs', 'aimRad', 'aimAgeMs']) assert.equal(lost[field], null);
const result = read('game-over-timeout.json').body;
assert.equal(result.elapsedTicks, rules.durationTicks);
assert.equal(result.finalTick, result.elapsedTicks);
process.stdout.write('PASS: field fixtures, canonical hash, geometry vectors and role views\n');
