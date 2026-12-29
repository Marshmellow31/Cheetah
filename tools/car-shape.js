/* Builds the shape of the 3D car and writes car3d/src/main/assets/car/car.mesh. Run: node tools/car-shape.js [body cell] [faint body cell] [cabin cell], in metres.
   Small triangles make phones shade the same pixel several times, so the cells are only as fine as the eye needs.
   Units are metres. +x front, +y up, +z the car's right (driver's side). A plain modern SUV of the same size as the user's: 4.55 x 1.88 x 1.74, wheelbase 2.70. */
const fs = require('fs');
const clamp = (v, a, b) => Math.min(b, Math.max(a, v));
const smax = (a, b, k) => { const h = Math.max(k - Math.abs(a - b), 0) / k; return Math.max(a, b) + h * h * k * .25; };
const smin = (a, b, k) => -smax(-a, -b, k);
function poly(P, x, y) {
    let d = 1e9, s = 1;
    for (let i = 0, j = P.length - 1; i < P.length; j = i++) {
    const a = P[i], b = P[j], ex = b[0] - a[0], ey = b[1] - a[1], wx = x - a[0], wy = y - a[1];
    const t = clamp((wx * ex + wy * ey) / (ex * ex + ey * ey), 0, 1), bx = wx - ex * t, by = wy - ey * t;
      d = Math.min(d, bx * bx + by * by);
    const c1 = y >= a[1], c2 = y < b[1], c3 = ex * wy > ey * wx;
      if ((c1 && c2 && c3) || (!c1 && !c2 && !c3)) s = -s;
    }
    return s * Math.sqrt(d);
  }

const WX = [1.40, -1.30], WY = .372;
const gauss = (v, c, w) => Math.exp(-((v - c) / w) * ((v - c) / w)), ss = (a, b, v) => { v = clamp((v - a) / (b - a), 0, 1); return v * v * (3 - 2 * v); };
// Side silhouette without the cabin, plan view, cabin silhouette.
const SIDE = [[-2.10, .36], [-2.225, .45], [-2.265, .62], [-2.268, .86], [-2.245, 1.06], [-2.19, 1.20], [-1.2, 1.215], [0, 1.175], [.98, 1.135], [1.45, 1.115], [1.82, 1.075], [2.06, 1.015], [2.185, .925], [2.235, .78], [2.235, .56], [2.19, .41], [2.04, .31], [1.4, .25], [-1.5, .27]];
const PLAN = [[-2.30, -1], [-2.295, .40], [-2.245, .66], [-2.11, .815], [-1.75, .885], [-1.2, .902], [.9, .902], [1.45, .892], [1.82, .850], [2.05, .735], [2.185, .53], [2.255, .26], [2.27, 0], [2.27, -1]];
const GH = [[1.16, 1.00], [1.04, 1.125], [.34, 1.565], [.10, 1.648], [-.27, 1.692], [-.8, 1.704], [-1.5, 1.668], [-2.00, 1.606], [-2.08, 1.56], [-2.225, 1.18], [-2.2, 1.00]];
const W = [[.20, .80], [.32, .842], [.46, .882], [.60, .889], [.76, .884], [.90, .894], [.99, .903], [1.07, .897], [1.14, .872], [1.24, .825], [1.5, .70]];
function lerpW(y) { if (y <= W[0][0]) return W[0][1]; for (let i = 1; i < W.length; i++) if (y < W[i][0]) { const t = (y - W[i - 1][0]) / (W[i][0] - W[i - 1][0]); return W[i - 1][1] + (W[i][1] - W[i - 1][1]) * t; } return W[W.length - 1][1]; }
const WT = Array.from({ length: 161 }, (_, i) => { let s = 0, n = 0; for (let k = -6; k <= 6; k++) { const g = Math.exp(-k * k / 14); s += lerpW(.1 + i * .01 + k * .012) * g; n += g; } return s / n; });
const width = y => { const f = clamp((y - .1) / .01, 0, 159.99), i = f | 0; return WT[i] + (WT[i + 1] - WT[i]) * (f - i); };
function sdf(x, y, z) {
  const az = Math.abs(z);
  let off = .905 - width(y);
  off -= .022 * gauss(x, -1.38, .56) * gauss(y, 1.00, .15) + .014 * gauss(x, 1.42, .46) * gauss(y, .96, .13); // haunch over the rear wheel, front wing
  off += .050 * ss(.42, .30, y) * ss(1.0, .7, Math.abs(x + .0));                                          // sill tucks in between the wheels
  const crown = y > .88 ? .046 * z * z + (x > .95 ? -.010 * ss(.66, .44, az) : 0) : 0;                    // curved bonnet with a raised centre
  let body = smax(poly(SIDE, x + .055 * z * z * (x > 0 ? 1 : -.7), y + crown), poly(PLAN, x, az + off), .10);
  const taper = Math.max(0, x - .25) * .055 + Math.max(0, -1.25 - x) * .085;
  const side = (az - (.838 - .345 * (y - 1.14) - taper)) * .945;
  const gh = smax(poly(GH, x + (x > 0 ? .17 : -.10) * z * z, y + .045 * z * z), side, .085);
  let d = smin(body, gh, .030);
  for (const wx of WX) { // body-coloured flares standing proud of the doors
    const r = Math.hypot(x - wx, y - WY);
    d = smin(d, smax(r - .520, az - .910, .09), .10);
  }
  // Tailgate spoiler
  const sx = Math.abs(x + 2.02) - .115, sy = Math.abs(y - (1.603 - .03 * z * z + (x + 2.02) * .13)) - .018, sz = az - .60;
  d = smin(d, Math.hypot(Math.max(sx + .02, 0), Math.max(sy + .02, 0), Math.max(sz + .02, 0)) + Math.min(Math.max(sx, sy, sz) + .02, 0) - .02, .05);
  return d;
}
  /* Surface nets on the +z half, then mirrored. */
function mesh(f, lo, hi, h, mirror) {
  const n = [0, 1, 2].map(i => Math.ceil((hi[i] - lo[i]) / h) + 1), [nx, ny, nz] = n;
  const V = new Float32Array(nx * ny * nz), id = (i, j, k) => i + nx * (j + ny * k);
  for (let k = 0; k < nz; k++) for (let j = 0; j < ny; j++) for (let i = 0; i < nx; i++) V[id(i, j, k)] = f(lo[0] + i * h, lo[1] + j * h, lo[2] + k * h);
  const vi = new Int32Array(nx * ny * nz).fill(-1), P = [], I = [];
  const E = [[0, 1], [2, 3], [4, 5], [6, 7], [0, 2], [1, 3], [4, 6], [5, 7], [0, 4], [1, 5], [2, 6], [3, 7]], c = new Float32Array(8);
  for (let k = 0; k < nz - 1; k++) for (let j = 0; j < ny - 1; j++) for (let i = 0; i < nx - 1; i++) {
    let m = 0;
    for (let q = 0; q < 8; q++) { c[q] = V[id(i + (q & 1), j + (q >> 1 & 1), k + (q >> 2))]; if (c[q] < 0) m |= 1 << q; }
    if (m === 0 || m === 255) continue;
    let x = 0, y = 0, z = 0, t = 0;
    for (const [a, b] of E) if ((c[a] < 0) !== (c[b] < 0)) {
      const s = c[a] / (c[a] - c[b]);
      x += (a & 1) + ((b & 1) - (a & 1)) * s; y += (a >> 1 & 1) + ((b >> 1 & 1) - (a >> 1 & 1)) * s; z += (a >> 2) + ((b >> 2) - (a >> 2)) * s; t++;
    }
    vi[id(i, j, k)] = P.length / 3;
    P.push(lo[0] + (i + x / t) * h, lo[1] + (j + y / t) * h, lo[2] + (k + z / t) * h);
  }
  const quad = (a, b, cc, d, flip) => { if (a < 0 || b < 0 || cc < 0 || d < 0) return; flip ? I.push(a, cc, b, a, d, cc) : I.push(a, b, cc, a, cc, d); };
  for (let k = 1; k < nz - 1; k++) for (let j = 1; j < ny - 1; j++) for (let i = 1; i < nx - 1; i++) {
    const s = V[id(i, j, k)] < 0;
    if (s !== (V[id(i + 1, j, k)] < 0)) quad(vi[id(i, j - 1, k - 1)], vi[id(i, j, k - 1)], vi[id(i, j, k)], vi[id(i, j - 1, k)], !s);
    if (s !== (V[id(i, j + 1, k)] < 0)) quad(vi[id(i - 1, j, k - 1)], vi[id(i - 1, j, k)], vi[id(i, j, k)], vi[id(i, j, k - 1)], !s);
    if (s !== (V[id(i, j, k + 1)] < 0)) quad(vi[id(i - 1, j - 1, k)], vi[id(i, j - 1, k)], vi[id(i, j, k)], vi[id(i - 1, j, k)], !s);
  }
  const nv = P.length / 3, N = new Float32Array(P.length), e = .012;
  for (let v = 0; v < nv; v++) {
    let x = P[3 * v], y = P[3 * v + 1], z = P[3 * v + 2], gx, gy, gz, l;
    for (let it = 0; it < 3; it++) {
      gx = f(x + e, y, z) - f(x - e, y, z); gy = f(x, y + e, z) - f(x, y - e, z); gz = f(x, y, z + e) - f(x, y, z - e);
      l = Math.hypot(gx, gy, gz) || 1; gx /= l; gy /= l; gz /= l;
      if (it < 2) { const d = clamp(f(x, y, z), -h, h) * .9; x -= gx * d; y -= gy * d; z -= gz * d; }
    }
    if (mirror && P[3 * v + 2] < h * .75) z = Math.max(z, 0);
    P[3 * v] = x; P[3 * v + 1] = y; P[3 * v + 2] = z; N[3 * v] = gx; N[3 * v + 1] = gy; N[3 * v + 2] = gz;
  }
  if (mirror) {
    const ni = I.length, A = Array.from(N);
    for (let v = 0; v < nv; v++) { P.push(P[3 * v], P[3 * v + 1], -P[3 * v + 2]); A.push(N[3 * v], N[3 * v + 1], -N[3 * v + 2]); }
    for (let t = 0; t < ni; t += 3) I.push(I[t] + nv, I[t + 2] + nv, I[t + 1] + nv);
    return { P: new Float32Array(P), N: new Float32Array(A), I: new Uint32Array(I) };
  }
  return { P: new Float32Array(P), N, I: new Uint32Array(I) };
}

const rbox = (x, y, z, cx, cy, cz, sx, sy, sz, r) => {
  const a = Math.abs(x - cx) - sx + r, b = Math.abs(y - cy) - sy + r, c = Math.abs(z - cz) - sz + r;
  return Math.hypot(Math.max(a, 0), Math.max(b, 0), Math.max(c, 0)) + Math.min(Math.max(a, b, c), 0) - r;
};
function mirror(x, y, z) {
  const cap = rbox(x + (z - 1) * .25 - (y - 1.2) * .25, y, z, .70, 1.205, 1.005, .070, .072, .118, .055);
  const arm = rbox(x, y, z, .715, 1.135, .90, .045, .018, .11, .016);
  return smin(cap, arm, .02);
}
function cabin(x, y, z) {
  const az = Math.abs(z);
  let d = rbox(x, y + az * az * .06, z, .83, .955, 0, .20, .125, .73, .07);                 // dashboard
  d = smin(d, rbox(x, y, z, .635, 1.075, 0, .02, .065, .17, .02), .02);                     // screen
  d = Math.min(d, rbox(x, y, z, .30, .60, 0, .46, .13, .10, .05));                         // centre console
  d = Math.min(d, rbox(x, y, z, -.55, .335, 0, 1.50, .03, .74, .03));                      // floor
  const row = (cx, cz, w, top) => {
    const lean = x + (y - .62) * .24;
    const cushion = rbox(x, y - .10 * (x - cx), z, cx, .575, cz, .265, .085, w, .07);
    const back = rbox(lean, y, z, cx - .25, .62 + (top - .60) / 2, cz, .068 + .012 * gauss(Math.abs(z - cz), w, .10), (top - .55) / 2, w, .06);
    d = Math.min(d, smin(cushion, back, .03), rbox(lean, y, z, cx - .25, top + .125, cz, .045, .075, Math.min(w, .125), .042), rbox(lean, y, z, cx - .25, top + .03, cz, .012, .06, .05, .01));
  };
  row(.20, az > 0 ? Math.sign(z) * .38 : .38, .245, 1.11);
  row(-.64, Math.sign(z || 1) * .37, .325, 1.10); row(-1.44, Math.sign(z || 1) * .32, .27, 1.02);
  return d;
}
  /* Rotational parts: profile [r, z] swept about z. */
function lathe(prof, seg) {
  const P = [], N = [], I = [], m = prof.length;
  for (let i = 0; i < m - 1; i++) {
    const [r0, z0] = prof[i], [r1, z1] = prof[i + 1], dr = r1 - r0, dz = z1 - z0, l = Math.hypot(dr, dz) || 1, nr = -dz / l, nz = dr / l, b = P.length / 3;
    for (let s = 0; s <= seg; s++) {
      const a = s / seg * Math.PI * 2, c = Math.cos(a), q = Math.sin(a);
      P.push(r0 * c, r0 * q, z0, r1 * c, r1 * q, z1); N.push(nr * c, nr * q, nz, nr * c, nr * q, nz);
      if (s < seg) { const o = b + s * 2; I.push(o, o + 2, o + 1, o + 1, o + 2, o + 3); }
    }
  }
  return { P: new Float32Array(P), N: new Float32Array(N), I: new Uint32Array(I) };
}
function tube(pts, r, mirrorZ) {
  const P = [], N = [], I = [], S = 10;
  for (const sgn of mirrorZ ? [1, -1] : [1]) {
    const base = P.length / 3;
    pts.forEach((p, i) => {
      const a = pts[Math.max(0, i - 1)], b = pts[Math.min(pts.length - 1, i + 1)];
      let t = [b[0] - a[0], b[1] - a[1], (b[2] - a[2])], l = Math.hypot(...t); t = t.map(v => v / l);
      let u = [-t[1], t[0], 0]; l = Math.hypot(...u) || 1; u = u.map(v => v / l);
      const w = [t[1] * u[2] - t[2] * u[1], t[2] * u[0] - t[0] * u[2], t[0] * u[1] - t[1] * u[0]];
      const rr = (i === 0 || i === pts.length - 1) ? r * .3 : r;
      for (let s = 0; s < S; s++) {
        const q = s / S * 2 * Math.PI, c = Math.cos(q), d = Math.sin(q), n = [0, 1, 2].map(k => u[k] * c + w[k] * d);
        P.push(p[0] + n[0] * rr, p[1] + n[1] * rr, (p[2] + n[2] * rr) * sgn); N.push(n[0], n[1], n[2] * sgn);
        if (i < pts.length - 1) { const o = base + i * S; I.push(o + s, o + (s + 1) % S, o + S + s, o + S + s, o + (s + 1) % S, o + S + (s + 1) % S); }
      }
    });
  }
  return { P: new Float32Array(P), N: new Float32Array(N), I: new Uint32Array(I) };
}

const all = (x, y, z) => Math.min(sdf(x, y, z), y);
function shade(g, f, reach) { // how much open space each point sees: gives soft contact shading for free
  const n = g.P.length / 3, A = new Float32Array(n);
  for (let v = 0; v < n; v++) {
    const [x, y, z] = [g.P[3 * v], g.P[3 * v + 1], g.P[3 * v + 2]], [a, b, c] = [g.N[3 * v], g.N[3 * v + 1], g.N[3 * v + 2]];
    let o = 0, w = 1;
    for (let i = 1; i <= 6; i++) { const h = reach * i / 6; o += w * Math.max(0, h - f(x + a * h, y + b * h, z + c * h)); w *= .72; }
    A[v] = clamp(1 - o * 1.15 / reach * .55, 0, 1);
  }
  g.A = A; return g;
}
/* The lamps at both ends need a heavier program than the doors between them, so they are separate pieces that meet without a gap. */
function cut(g, inside) {
  const pick = want => {
    const map = new Map(), P = [], N = [], A = [], I = [];
    for (let t = 0; t < g.I.length; t += 3) {
      const tri = [g.I[t], g.I[t + 1], g.I[t + 2]]; if (tri.every(v => inside(g.P[3 * v])) !== want) continue;
      for (const v of tri) { if (!map.has(v)) { map.set(v, map.size); for (let i = 0; i < 3; i++) { P.push(g.P[3 * v + i]); N.push(g.N[3 * v + i]); } A.push(g.A[v]); } I.push(map.get(v)); }
    }
    return { P: new Float32Array(P), N: new Float32Array(N), A: new Float32Array(A), I: new Uint32Array(I) };
  };
  return [pick(true), pick(false)];
}
const t = [];
for (let i = 0; i <= 28; i++) { const s = i / 28, x = .10 - 1.96 * s; const lift = .042 * Math.pow(Math.sin(Math.PI * Math.min(1, s * 1.02)), .55); let y = 1.73; while (sdf(x, y, .60) > 0) y -= .002; t.push([x, y + lift - .004, .60 - .012 * s]); }
const wheelRing = [];
for (let i = 0; i <= 40; i++) { const a = i / 40 * Math.PI * 2, c = Math.cos(a) * .185, s = Math.sin(a) * .185; wheelRing.push([.47 + s * .42, .965 + s * .90, .38 + c]); }
const t0 = Date.now();
const [FINE = .034, FAINT = .080, CABIN = .060] = process.argv.slice(2).map(Number);
const [sides, ends] = cut(shade(mesh(sdf, [-2.40, .15, -.05], [2.36, 1.80, 1.06], FINE, true), all, .30), x => x > -1.62 && x < 1.30);
const G = {
  sides, ends,
  // For the reflection in the floor and the body seen from inside.
  faint: shade(mesh(sdf, [-2.40, .15, -.05], [2.36, 1.80, 1.06], FAINT, true), all, .30),
  mirror: mesh(mirror, [.56, 1.06, .76], [.84, 1.33, 1.17], .016, false),
  cabin: shade(mesh(cabin, [-2.0, .26, -.06], [1.12, 1.42, .88], CABIN, true), cabin, .22),
  tyre: lathe([[.272, .085], [.284, .110], [.312, .119], [.340, .116], [.361, .100], [.369, .072], [.371, 0], [.369, -.072], [.361, -.10], [.340, -.116], [.284, -.110], [.272, -.085]], 72),
  rim: lathe([[0, .070], [.034, .070], [.040, .060], [.075, .055], [.236, .078], [.254, .092], [.272, .106], [.280, .100], [.274, .080], [.262, .02], [.262, -.09]], 72),
  well: lathe([[.437, .925], [.437, .56], [.0, .56]], 48),
  rails: tube(t, .017, true),
  steer: tube(wheelRing, .017, false),
};
// Both mirrors
{ const g = G.mirror, n = g.P.length / 3, P = Array.from(g.P), N = Array.from(g.N), I = Array.from(g.I), m = I.length; for (let v = 0; v < n; v++) { P.push(P[3 * v], P[3 * v + 1], -P[3 * v + 2]); N.push(N[3 * v], N[3 * v + 1], -N[3 * v + 2]); } for (let k = 0; k < m; k += 3) I.push(I[k] + n, I[k + 2] + n, I[k + 1] + n); G.mirror = { P, N, I }; }
/* Packed as 16-bit positions (0.1 mm steps of 5 m / 32767), folded 16-bit normals, 8-bit shading. */
const SCALE = 3 / 32767, files = []; let bytes = 0;
for (const k in G) {
  const g = G[k], n = g.P.length / 3, b = Buffer.alloc(n * 12), wide = n > 65535, ib = Buffer.from((wide ? new Uint32Array(g.I) : new Uint16Array(g.I)).buffer);
  for (let v = 0; v < n; v++) {
    for (let i = 0; i < 3; i++) b.writeInt16LE(clamp(Math.round(g.P[3 * v + i] / SCALE), -32767, 32767), v * 12 + i * 2);
    const [nx, ny, nz] = [g.N[3 * v], g.N[3 * v + 1], g.N[3 * v + 2]], l = Math.abs(nx) + Math.abs(ny) + Math.abs(nz) || 1; let ox = nx / l, oy = ny / l;
    if (nz < 0) [ox, oy] = [(1 - Math.abs(oy)) * (ox < 0 ? -1 : 1), (1 - Math.abs(ox)) * (oy < 0 ? -1 : 1)];
    b.writeInt16LE(Math.round(ox * 32767), v * 12 + 6); b.writeInt16LE(Math.round(oy * 32767), v * 12 + 8);
    b.writeUInt8(Math.round((g.A ? g.A[v] : 1) * 255), v * 12 + 10);
  }
  const head = Buffer.alloc(24); head.write(k, 0, 'latin1'); [g.I.length, wide ? 1 : 0, b.length, ib.length].forEach((x, i) => head.writeInt32LE(x, 8 + 4 * i));
  files.push(head, b, ib); bytes += b.length + ib.length;
  console.log(k, n, 'points', g.I.length / 3, 'triangles');
}
const count = Buffer.alloc(4); count.writeInt32LE(Object.keys(G).length);
fs.writeFileSync(__dirname + '/../car3d/src/main/assets/car/car.mesh', Buffer.concat([count, ...files]));
console.log((bytes / 1024 | 0) + ' KB,', (Date.now() - t0) / 1000, 's');
