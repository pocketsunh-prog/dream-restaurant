// ============================================================================
// build.js — 餐廳平面：格局產生、擺放合法性、桌椅與座位推導、裝潢分數
// 契約見 docs/ARCHITECTURE.md §3.5
// ============================================================================
import { furnitureById, furnitureByCategory } from '../data/furniture.js';
import { GRID_W, GRID_H } from '../core/balance.js';

export const TILE_TYPES = ['floor', 'wall', 'door', 'kitchen', 'pass', 'restroom', 'void'];

/**
 * 各地點的格局差異（門的位置、廚房大小、隔間牆）。
 * 座標以 26×17 的網格為準（GRID_W / GRID_H）；廚房一律從 (1,1) 起，
 * 出餐口在廚房下緣，廁所在東北／東南／西北角，大門在南牆。
 * LOCATIONS 裡的每個 id 都必須在這裡有一筆（否則會落回 DEFAULT_VARIANT）。
 *
 * 選用欄位 `items`：搬到這個地點時就先擺好的傢俱（例如八人宴會長桌）。
 * 會依序用 canPlace 檢查、跳過放不下的，並自動配椅子；沒寫 items 的地點維持空店面
 * （和原本六個地點的行為一致）。items 必須排在「玩家自己擺的桌子」之前才搶得到椅子位。
 */
const LAYOUT_VARIANTS = {
  // 六個原始地點：維持空店面（搬家後要自己重新規劃動線）
  zhongli_xinming: { doorX: 12, kitchen: { x0: 1, y0: 1, x1: 8, y1: 4 }, restroom: 'NE', partitions: [] },
  keelung_miaokou: { doorX: 14, kitchen: { x0: 1, y0: 1, x1: 9, y1: 4 }, restroom: 'NW', partitions: [] },
  taipei_nanyang: { doorX: 8, kitchen: { x0: 1, y0: 1, x1: 7, y1: 5 }, restroom: 'SE', partitions: [[18, 8], [18, 9], [18, 10]] },
  taichung_zhonghua: { doorX: 17, kitchen: { x0: 1, y0: 1, x1: 11, y1: 3 }, restroom: 'NE', partitions: [[14, 10], [14, 11]] },
  tainan_dongdi: { doorX: 10, kitchen: { x0: 1, y0: 1, x1: 8, y1: 5 }, restroom: 'SE', partitions: [] },
  kaohsiung_xinkujiang: { doorX: 18, kitchen: { x0: 1, y0: 1, x1: 9, y1: 4 }, restroom: 'NW', partitions: [[16, 5], [16, 6]] },

  // 新增的城市：附一張八人宴會長桌當作「大桌餐廳」的招牌（旅行團／家族客人最愛）
  yilan_luodong: { doorX: 5, kitchen: { x0: 1, y0: 1, x1: 8, y1: 4 }, restroom: 'SE', partitions: [[20, 9], [20, 10]], items: [{ typeId: 'table_set_8b', x: 5, y: 6 }] },
  chiayi_wenhua: { doorX: 11, kitchen: { x0: 1, y0: 1, x1: 10, y1: 4 }, restroom: 'SE', partitions: [[13, 13], [14, 13]], items: [{ typeId: 'table_set_8b', x: 5, y: 6 }] },
  changhua_baguashan: { doorX: 15, kitchen: { x0: 1, y0: 1, x1: 12, y1: 3 }, restroom: 'NE', partitions: [[15, 8], [15, 9]], items: [{ typeId: 'table_set_8b', x: 5, y: 6 }] },
  hualien_dongdamen: { doorX: 19, kitchen: { x0: 1, y0: 1, x1: 9, y1: 5 }, restroom: 'SE', partitions: [], items: [{ typeId: 'table_set_8b', x: 5, y: 6 }] },
  tainan_anping: { doorX: 21, kitchen: { x0: 1, y0: 1, x1: 11, y1: 4 }, restroom: 'NW', partitions: [[6, 8]], items: [{ typeId: 'table_set_8b', x: 5, y: 6 }] },
  hsinchu_science_park: { doorX: 13, kitchen: { x0: 1, y0: 1, x1: 11, y1: 4 }, restroom: 'SE', partitions: [[22, 6]], items: [{ typeId: 'table_set_8b', x: 5, y: 6 }] },
  pingtung_kenting: { doorX: 8, kitchen: { x0: 1, y0: 1, x1: 10, y1: 5 }, restroom: 'NW', partitions: [[19, 12], [19, 13]], items: [{ typeId: 'table_set_8b', x: 5, y: 6 }] },
  penghu_magong: { doorX: 15, kitchen: { x0: 1, y0: 1, x1: 12, y1: 4 }, restroom: 'NE', partitions: [], items: [{ typeId: 'table_set_8b', x: 5, y: 6 }] }
};

const DEFAULT_VARIANT = LAYOUT_VARIANTS.zhongli_xinming;

export function tileIndex(layout, x, y) {
  return y * layout.gridW + x;
}

export function inBounds(layout, x, y) {
  return x >= 0 && y >= 0 && x < layout.gridW && y < layout.gridH;
}

export function tileAt(layout, x, y) {
  if (!inBounds(layout, x, y)) return 'void';
  return layout.tiles[tileIndex(layout, x, y)] || 'void';
}

export function setTile(layout, x, y, type) {
  if (!inBounds(layout, x, y)) return false;
  layout.tiles[tileIndex(layout, x, y)] = type;
  return true;
}

/**
 * 產生某地點的預設格局。
 * 全部地點都是 26×17 等角網格；差異在於大門位置、廚房大小、廁所方位與隔間牆。
 * 若該地點的 variant 有 `items`，會先擺好這些傢俱並自動配椅子（見 LAYOUT_VARIANTS 的說明）。
 * @param {string} locationId
 * @param {{nextUid?: Function}} [opts] 需要配椅子時用的 uid 產生器（預設沿用 state 的 uidSeq 風格）
 */
export function defaultLayout(locationId, opts = {}) {
  const v = LAYOUT_VARIANTS[locationId] || DEFAULT_VARIANT;
  const gridW = GRID_W;
  const gridH = GRID_H;
  const tiles = new Array(gridW * gridH).fill('floor');
  const layout = {
    gridW, gridH, tiles,
    items: [],
    door: { x: v.doorX, y: gridH - 1 },
    outside: { x: v.doorX, y: gridH - 0.5 },
    kitchenTiles: [],
    passTiles: [],
    restroomTiles: [],
    sidewalk: { y: gridH - 0.5, x0: 1, x1: gridW - 2 }
  };

  const put = (x, y, t) => { if (inBounds(layout, x, y)) tiles[y * gridW + x] = t; };

  // 外牆
  for (let x = 0; x < gridW; x++) { put(x, 0, 'wall'); put(x, gridH - 1, 'wall'); }
  for (let y = 0; y < gridH; y++) { put(0, y, 'wall'); put(gridW - 1, y, 'wall'); }

  // 廚房（左上區塊）
  const k = v.kitchen;
  for (let y = k.y0; y <= k.y1; y++) {
    for (let x = k.x0; x <= k.x1; x++) {
      put(x, y, 'kitchen');
      layout.kitchenTiles.push({ x, y });
    }
  }
  // 出餐口（廚房下緣，服務生取餐處）
  // 刻意選在「桌子的間隔欄」上（x0+2 起每 3 格），避免佔用靠牆那排桌子的北側座位格。
  const passXs = [];
  for (let x = k.x0 + 2; x <= k.x1 - 1; x += 3) passXs.push(x);
  if (!passXs.length) passXs.push(k.x0);
  for (const px of passXs) {
    put(px, k.y1 + 1, 'pass');
    layout.passTiles.push({ x: px, y: k.y1 + 1 });
  }

  // 廁所
  const rw = 2; const rh = 2;
  let rx = gridW - 1 - rw; let ry = 1;
  if (v.restroom === 'NW') { rx = 1 + (k.x1 - k.x0) + 2; ry = 1; }
  if (v.restroom === 'NE') { rx = gridW - 1 - rw; ry = 1; }
  if (v.restroom === 'SE') { rx = gridW - 1 - rw; ry = gridH - 1 - rh; }
  for (let y = ry; y < ry + rh; y++) {
    for (let x = rx; x < rx + rw; x++) {
      if (tileAt(layout, x, y) === 'floor') {
        put(x, y, 'restroom');
        layout.restroomTiles.push({ x, y });
      }
    }
  }
  layout.restroom = layout.restroomTiles[0] ? { ...layout.restroomTiles[0] } : null;

  // 隔間牆（增加動線難度）
  for (const [px, py] of v.partitions || []) {
    if (tileAt(layout, px, py) === 'floor') put(px, py, 'wall');
  }

  // 大門（南牆）
  put(layout.door.x, layout.door.y, 'door');

  // 地點專屬的開場傢俱（可選）。依序嘗試：放不下就跳過；桌椅套組會自己帶椅子。
  if (Array.isArray(v.items) && v.items.length) {
    for (const spot of v.items) {
      const def = furnitureById(spot && spot.typeId);
      if (!def) continue;
      const x = Math.round(spot.x); const y = Math.round(spot.y);
      if (!canPlace(layout, def.id, x, y).ok) continue;
      const item = {
        uid: 'set' + (layout.items.length + 1) + '_' + locationId,
        typeId: def.id, x, y,
        w: def.w || 1, h: def.h || 1,
        rot: spot.rot || 0, durability: 100, broken: false
      };
      layout.items.push(item);
      if (def.category === 'table') refreshTableSetChairs(layout, item);
    }
  }

  recomputeReachability(layout);
  return layout;
}

/* ------------------------------------------------------------ 佔用與通行 */

/**
 * 一件傢俱「實際佔用」的格數。
 * 旋轉 90°／270° 時矩形腳印會換邊（w ↔ h），而 MOVE_FURNITURE／PLACE_FURNITURE
 * 只會寫 item.w/item.h，其他建立路徑（開局傢俱、defaultLayout 的 items、舊存檔）
 * 可能留下沒同步的 w/h —— 這裡一律以 def 為基準算出真正的腳印，
 * 否則 collision 判斷會用「沒旋轉」的腳印，讓桌子底下被塞進裝飾品。
 */
export function itemFootprint(item, def) {
  const d = def || furnitureById(item && item.typeId);
  let w = Math.max(1, Math.round(item?.w || d?.w || 1));
  let h = Math.max(1, Math.round(item?.h || d?.h || 1));
  const rot = ((Math.round(Number(item?.rot) || 0) % 4) + 4) % 4;
  const dw = Math.max(1, Math.round(d?.w || 1));
  const dh = Math.max(1, Math.round(d?.h || 1));
  if (dw !== dh && rot % 2 === 1 && w === dw && h === dh) { const t = w; w = h; h = t; }
  return { w, h };
}

/** 取得覆蓋某格的可阻擋傢俱 */
export function blockingItemAt(layout, x, y) {
  for (const item of layout.items) {
    const def = furnitureById(item.typeId);
    const { w, h } = itemFootprint(item, def);
    if (x >= item.x && x < item.x + w && y >= item.y && y < item.y + h) {
      if (def?.blocks) return item;
    }
  }
  return null;
}

export function itemAt(layout, x, y) {
  for (const item of layout.items) {
    const def = furnitureById(item.typeId);
    const { w, h } = itemFootprint(item, def);
    if (x >= item.x && x < item.x + w && y >= item.y && y < item.y + h) return item;
  }
  return null;
}

export function isOccupied(layout, x, y, ignoreUid = null) {
  for (const item of layout.items) {
    if (ignoreUid && item.uid === ignoreUid) continue;
    const def = furnitureById(item.typeId);
    const { w, h } = itemFootprint(item, def);
    if (x >= item.x && x < item.x + w && y >= item.y && y < item.y + h) return item;
  }
  return null;
}

export function isWalkableTile(layout, x, y) {
  const t = tileAt(layout, x, y);
  if (t !== 'floor' && t !== 'door' && t !== 'pass' && t !== 'restroom') return false;
  // 座位格（椅子）可通行；桌椅本身已在 blockingItemAt 判斷
  return !blockingItemAt(layout, x, y);
}

/** 從大門洪水填充，標記可達格（顧客動線） */
export function recomputeReachability(layout) {
  const total = layout.gridW * layout.gridH;
  const reach = new Uint8Array(total);
  const fromPass = new Uint8Array(total);
  const gx = layout.gridW; const gy = layout.gridH;
  const key = (x, y) => y * gx + x;

  const flood = (starts, out) => {
    const queue = [];
    for (const s of starts) {
      if (!s) continue;
      if (!isWalkableTile(layout, s.x, s.y)) {
        // 大門可能被堵住：改從鄰格出發
        const alt = [
          { x: s.x, y: s.y - 1 }, { x: s.x - 1, y: s.y }, { x: s.x + 1, y: s.y }, { x: s.x, y: s.y + 1 }
        ].find((p) => isWalkableTile(layout, p.x, p.y));
        if (!alt) continue;
        if (!out[key(alt.x, alt.y)]) { out[key(alt.x, alt.y)] = 1; queue.push(alt); }
        continue;
      }
      if (!out[key(s.x, s.y)]) { out[key(s.x, s.y)] = 1; queue.push(s); }
    }
    while (queue.length) {
      const { x, y } = queue.shift();
      const dirs = [[1, 0], [-1, 0], [0, 1], [0, -1]];
      for (const [dx, dy] of dirs) {
        const nx = x + dx; const ny = y + dy;
        if (nx < 0 || ny < 0 || nx >= gx || ny >= gy) continue;
        const kk = key(nx, ny);
        if (out[kk]) continue;
        if (!isWalkableTile(layout, nx, ny)) continue;
        out[kk] = 1;
        queue.push({ x: nx, y: ny });
      }
    }
  };

  flood([layout.door], reach);
  flood(layout.passTiles.length ? layout.passTiles : [{ x: 1, y: 1 }], fromPass);
  layout.reach = reach;
  layout.reachFromPass = fromPass;
  return reach;
}

export function isReachable(layout, x, y, from = 'door') {
  const map = from === 'pass' ? layout.reachFromPass : layout.reach;
  if (!map) recomputeReachability(layout);
  const m = from === 'pass' ? layout.reachFromPass : layout.reach;
  if (!inBounds(layout, x, y)) return false;
  return !!m[y * layout.gridW + x];
}

/* ------------------------------------------------------------- 擺放合法性 */

/** 目前有多少個座位同時連通大門與出餐口（可用座位數） */
export function reachableSeatCount(layout) {
  let count = 0;
  for (const table of computeTables(layout)) {
    for (const s of table.seats) {
      if (s.reachDoor && s.reachPass) count += 1;
    }
  }
  return count;
}

/**
 * @returns {{ok:boolean, error?:string}}
 */
export function canPlace(layout, typeId, x, y, ignoreUid = null) {
  const def = furnitureById(typeId);
  if (!def) return { ok: false, error: '沒有這件傢俱' };
  const w = def.w || 1;
  const h = def.h || 1;
  if (x < 0 || y < 0 || x + w > layout.gridW || y + h > layout.gridH) {
    return { ok: false, error: '超出餐廳範圍' };
  }
  const wallMount = def.category === 'equipment';
  for (let i = 0; i < w; i++) {
    for (let j = 0; j < h; j++) {
      const tx = x + i; const ty = y + j;
      const t = tileAt(layout, tx, ty);
      if (wallMount) {
        if (t !== 'wall' && t !== 'floor') return { ok: false, error: '設備只能裝在牆面或空地上' };
      } else if (t !== 'floor') {
        return { ok: false, error: '只能擺在用餐區地板上' };
      }
      const occ = isOccupied(layout, tx, ty, ignoreUid);
      if (occ) return { ok: false, error: '這個位置已經有東西了' };
    }
  }
  // 會阻擋通行的傢俱不能破壞動線：擺上去之後「連通大門與出餐口的座位數」不得減少
  if (def.blocks) {
    const before = reachableSeatCount(layout);
    const fake = { uid: '__tmp__', typeId, x, y, w, h };
    layout.items.push(fake);
    recomputeReachability(layout);
    const after = reachableSeatCount(layout);
    layout.items.pop();
    recomputeReachability(layout);
    if (after < before) {
      return { ok: false, error: '這樣擺會擋住動線，客人進不來或服務生走不到出餐口' };
    }
    if (before === 0 && after === 0 && def.category === 'table') {
      return { ok: false, error: '這張桌子客人走不到，換個位置吧' };
    }
  }
  return { ok: true };
}

/** 自動找一個合法位置（設備優先用牆面） */
export function findAutoPlace(layout, typeId) {
  const def = furnitureById(typeId);
  if (!def) return null;
  const wallsFirst = def.category === 'equipment';
  const order = [];
  for (let y = 1; y < layout.gridH - 1; y++) {
    for (let x = 1; x < layout.gridW - 1; x++) order.push({ x, y });
  }
  if (wallsFirst) {
    order.sort((a, b) => {
      const wa = tileAt(layout, a.x, a.y) === 'wall' ? 0 : 1;
      const wb = tileAt(layout, b.x, b.y) === 'wall' ? 0 : 1;
      return wa - wb;
    });
  }
  for (const p of order) {
    if (canPlace(layout, typeId, p.x, p.y).ok) return p;
  }
  return null;
}

/* --------------------------------------------------------- 桌椅與座位推導 */

const SIDE_DIRS = [
  { dx: 0, dy: -1, facing: 'S' },
  { dx: 0, dy: 1, facing: 'N' },
  { dx: -1, dy: 0, facing: 'E' },
  { dx: 1, dy: 0, facing: 'W' }
];

/**
 * 由 layout.items 推導桌子與座位。
 *
 * 座位＝桌椅套組自己帶的椅子（`item.chairs`）＋周圍可通行的地板備位。
 * 舊存檔若還留著獨立椅子，migrate() 已經折進 `item.chairs`（見 core/state.js）。
 */
export function computeTables(layout) {
  const tables = [];
  const claimed = new Set();

  for (const item of layout.items) {
    const def = furnitureById(item.typeId);
    if (!def || def.category !== 'table') continue;
    const w = item.w || def.w || 1;
    const h = item.h || def.h || 1;
    const seats = [];

    // 套組自帶的椅子就是座位（每張椅子對應一個座位）
    for (const chair of item.chairs || []) {
      const key = chair.x + ',' + chair.y;
      if (claimed.has(key)) continue;
      if (!isWalkableTileSimple(layout, chair.x, chair.y)) continue;
      const facing = chair.facing || facingOfChair(item, w, h, chair.x, chair.y);
      claimed.add(key);
      seats.push({ x: chair.x, y: chair.y, facing, chair: true, key });
    }

    // 空位補齊：周圍可通行的地板格（椅子被牆或走道擋掉時的備位）
    if (seats.length < (def.seats || 2)) {
      const SIDE = [[0, -1, 'S'], [0, 1, 'N'], [-1, 0, 'E'], [1, 0, 'W']];
      for (const [ddx, ddy, f] of SIDE) {
        for (let i = 0; i < w && seats.length < (def.seats || 2); i++) {
          for (let j = 0; j < h && seats.length < (def.seats || 2); j++) {
            const tx = item.x + i + ddx;
            const ty = item.y + j + ddy;
            const key = tx + ',' + ty;
            if (claimed.has(key)) continue;
            if (!isWalkableTileSimple(layout, tx, ty)) continue;
            claimed.add(key);
            seats.push({ x: tx, y: ty, facing: f, chair: false, key });
          }
        }
      }
    }

    const maxSeats = Math.min(def.seats || 2, seats.length);
    const finalSeats = seats.slice(0, maxSeats).map((c) => {
      claimed.add(c.key);
      const reachDoor = isReachable(layout, c.x, c.y, 'door');
      const reachPass = isReachable(layout, c.x, c.y, 'pass');
      return { x: c.x, y: c.y, facing: c.facing, chair: c.chair, reachDoor, reachPass };
    });

    tables.push({
      uid: item.uid,
      itemUid: item.uid,
      x: item.x,
      y: item.y,
      w, h,
      name: def.name,
      seats: finalSeats,
      usable: finalSeats.length > 0 && finalSeats.some((s) => s.reachDoor && s.reachPass),
      serviceTile: finalSeats.find((s) => s.reachPass) || finalSeats[0] || null,
      occupants: [],
      state: 'clean',
      dirtySince: null,
      waiterUid: null
    });
  }
  return tables;
}

/** 椅子面向桌子中心的方向（備用：item.chairs 沒寫 facing 時） */
function facingOfChair(item, w, h, cx, cy) {
  const dx = cx - (item.x + w / 2);
  const dy = cy - (item.y + h / 2);
  return Math.abs(dx) > Math.abs(dy) ? (dx > 0 ? 'E' : 'W') : (dy > 0 ? 'S' : 'N');
}

/** 檢查一格是否為可通行的地板（模組層級，供 canPlace 等使用） */
function isWalkableTileSimple(layout, x, y) {
  if (x < 0 || y < 0 || x >= layout.gridW || y >= layout.gridH) return false;
  const t = layout.tiles[y * layout.gridW + x];
  if (t !== 'floor') return false;
  return !blockingItemAt(layout, x, y);
}

/** 裝潢分數（風格相符加成） */
export function decorScore(layout, location) {
  let total = 0;
  let matched = 0;
  let count = 0;
  const style = location?.decorStyle;
  for (const item of layout.items) {
    const def = furnitureById(item.typeId);
    if (!def) continue;
    const base = def.decorScore || 0;
    let mul = 1;
    if (style && def.style) {
      if (def.style === style) { mul = 1.35; matched++; }
      else if (def.style === 'plain') mul = 1;
      else mul = 0.8;
    }
    const wear = item.durability === undefined ? 1 : 0.6 + 0.4 * (Math.max(0, item.durability) / 100);
    total += base * mul * wear;
    count++;
  }
  const avg = count ? total / count : 0;
  return { total: Math.round(total), avg: Math.round(avg), matched, count };
}

export function seatCount(tables) {
  return tables.reduce((sum, t) => sum + (t.usable ? t.seats.length : 0), 0);
}

export function totalSeatCount(tables) {
  return tables.reduce((sum, t) => sum + t.seats.length, 0);
}

export function layoutValue(layout) {
  let v = 0;
  for (const item of layout.items) {
    const def = furnitureById(item.typeId);
    v += def?.price || 0;
  }
  return v;
}

export function countBroken(layout) {
  return layout.items.filter((i) => i.broken).length;
}

export function repairableItems(layout) {
  return layout.items.filter((i) => (i.durability ?? 100) < 60 || i.broken);
}

export function findItem(layout, uid) {
  return layout.items.find((i) => i.uid === uid) || null;
}

/* ------------------------------------------------------------ 桌椅套組 */

/**
 * 旋轉值 → 面向（與 render/sprites.js 的 rotToDir 一致）。
 * 桌椅套組的椅子不再有獨立品項，所以不需要 orientChairs：椅子在
 * refreshTableSetChairs 產生時就由 `facing` 決定了朝向（椅子面向母桌）。
 */
export const ROT_OF_DIR = { S: 0, E: 1, N: 2, W: 3 };

export const DIR_OF_FACING = { S: 0, E: 1, N: 2, W: 3 };

/** 椅子站在桌子邊外側多少格（桌椅套組的座位環） */
const CHAIR_SLOT_OFF = 0.45;

/**
 * 桌椅套組的椅子要坐哪幾格（桌子四周的「座位環」）。
 *
 * 兩組候選，順序固定「北 → 南 → 西 → 東」：
 *  * **腳印外一圈（四角）**：舊版 autoPlaceChairs 的擺法。既有平面圖裡同一列
 *    的桌子間隔 4 格，只有四個角不會打架，保留它讓舊存檔／既有平面圖的座位不動。
 *  * **沿邊平均分佈**：站在某條邊外側 [CHAIR_SLOT_OFF] 格，沿邊 (邊長+1) 等分。
 *    2×2 的桌子只有四角的話最多 4 張，6／8 人桌要靠這一組才坐得滿。
 *
 * 兩個候選都要求「那一格是可坐的地板、沒被別的傢俱佔用、也不在 `claimed` 裡」
 * （`claimed` 是別張桌子已經配走的椅子格），而且一定落在自己的腳印外面，
 * 這樣桌椅套組的佔地（桌子 ∪ 椅子）才不會和別人重疊。
 */
export function tableChairSlots(layout, item, claimed = new Set()) {
  const def = furnitureById(item.typeId);
  if (!def || def.category !== 'table') return [];
  const w = Math.max(1, item.w || def.w || 1);
  const h = Math.max(1, item.h || def.h || 1);
  const out = [];
  const seen = new Set();
  const SIDE_DIRS = [
    { dx: 0, dy: -1, facing: 'S' },
    { dx: 0, dy: 1, facing: 'N' },
    { dx: -1, dy: 0, facing: 'E' },
    { dx: 1, dy: 0, facing: 'W' }
  ];
  const inBounds = (x, y) => x >= 0 && y >= 0 && x < layout.gridW && y < layout.gridH;
  const isFloorFree = (x, y) => {
    if (!inBounds(x, y)) return false;
    if (layout.tiles[y * layout.gridW + x] !== 'floor') return false;
    for (const it of layout.items) {
      if (it.uid === item.uid) continue;
      const d = furnitureById(it.typeId);
      const iw = Math.max(1, Math.round(it.w || d?.w || 1));
      const ih = Math.max(1, Math.round(it.h || d?.h || 1));
      if (x >= it.x && x < it.x + iw && y >= it.y && y < it.y + ih) return false;
    }
    return true;
  };
  const tryAdd = (gx, gy, facing) => {
    const insideSelf = gx >= item.x && gx < item.x + w && gy >= item.y && gy < item.y + h;
    if (insideSelf) return;
    const key = gx + ',' + gy;
    if (claimed.has(key)) return;
    if (seen.has(key)) return;
    seen.add(key);
    if (!isFloorFree(gx, gy)) return;
    out.push({ x: gx, y: gy, facing });
  };

  // 主順序：腳印外一圈（四角）
  for (const side of SIDE_DIRS) {
    for (let i = 0; i < w; i++) {
      for (let j = 0; j < h; j++) tryAdd(item.x + i + side.dx, item.y + j + side.dy, side.facing);
    }
  }
  // 補位：沿四條邊平均分佈
  for (let limit = 1; limit <= Math.max(w, h); limit++) {
    for (const side of SIDE_DIRS) {
      const along = side.dx !== 0 ? h : w;
      if (limit > along + 1) continue;
      const t = limit / (along + 1);
      const offset = side.dx !== 0
        ? (side.dx < 0 ? item.x - CHAIR_SLOT_OFF : item.x + w - 1 + CHAIR_SLOT_OFF)
        : (side.dy < 0 ? item.y - CHAIR_SLOT_OFF : item.y + h - 1 + CHAIR_SLOT_OFF);
      const cx = side.dx !== 0 ? offset : item.x - 0.5 + (w - 1) * t;
      const cy = side.dx !== 0 ? item.y - 0.5 + (h - 1) * t : offset;
      tryAdd(Math.round(cx), Math.round(cy), side.facing);
    }
  }
  return out;
}

/**
 * 依桌子目前的位置／腳印重算套組自己的椅子，寫進 `item.chairs`。回傳椅子數量。
 *
 * 上限是 `def.chairs`；候選位不足時（牆邊、隔壁桌壓在同一格）會少幾張，
 * 此時 computeTables 會用周圍地板格補備位座位。
 */
export function refreshTableSetChairs(layout, item) {
  const def = furnitureById(item.typeId);
  if (!def || def.category !== 'table') {
    delete item.chairs;
    return 0;
  }
  // 別的桌椅套組已經佔走的格子（自己的舊椅子不算，會被重算覆蓋）
  const claimed = new Set();
  for (const other of layout.items) {
    if (other.uid === item.uid) continue;
    for (const c of other.chairs || []) claimed.add(c.x + ',' + c.y);
  }
  const wanted = Math.min(def.seats || 0, def.chairs || def.seats || 0);
  item.chairs = tableChairSlots(layout, item, claimed).slice(0, wanted);
  return item.chairs.length;
}

/** 所有桌椅套組都重算一次自己的椅子（搬動／旋轉後、載入舊存檔後呼叫） */
export function refreshAllTableSetChairs(layout) {
  if (!layout || !Array.isArray(layout.items)) return 0;
  const tables = layout.items.filter((it) => furnitureById(it.typeId)?.category === 'table');
  // 先清空：排椅子時才不會撿到上一次自己排的位置（例如桌子剛搬走）
  for (const t of tables) delete t.chairs;
  // 依序配位，配走的位置就不會再給下一張桌子 —— 先拿到的人優先。
  // 平面圖同一列的桌子間隔 4 格、上下排只隔 2 格，四角的座位必須先被自己的桌子認領。
  const claimed = new Set();
  let n = 0;
  for (const t of tables) {
    const def = furnitureById(t.typeId);
    if (!def) continue;
    const wanted = Math.min(def.seats || 0, def.chairs || def.seats || 0);
    t.chairs = tableChairSlots(layout, t, claimed).slice(0, wanted);
    for (const c of t.chairs) claimed.add(c.x + ',' + c.y);
    n += t.chairs.length;
  }
  return n;
}

/** 把 item.w/item.h 同步成「旋轉後的實際腳印」（只修剛好顛倒的那種，不動手工指定的尺寸） */
export function syncFootprints(layout) {
  if (!layout || !Array.isArray(layout.items)) return 0;
  let fixed = 0;
  for (const item of layout.items) {
    const def = furnitureById(item.typeId);
    if (!def || def.w === def.h) continue;
    const rot = ((Math.round(Number(item.rot) || 0) % 4) + 4) % 4;
    if (rot % 2 === 0) continue;
    const w = Math.max(1, Math.round(item.w || def.w || 1));
    const h = Math.max(1, Math.round(item.h || def.h || 1));
    if (w === def.w && h === def.h) { item.w = h; item.h = w; fixed += 1; }
  }
  return fixed;
}

/** 重建 state.sim.tables（保留既有桌子的執行期狀態） */
export function rebuildTables(state) {
  const layout = state.layout;
  // 舊資料／外部工具可能留下「轉了但 w/h 沒跟著換」的傢俱，先修正再算佔用
  syncFootprints(layout);
  // 桌椅套組的椅子依桌子目前的位置重算（舊存檔可能還沒有 chairs 欄位）
  refreshAllTableSetChairs(layout);
  recomputeReachability(layout);
  const next = computeTables(layout);
  const prev = new Map((state.sim?.tables || []).map((t) => [t.uid, t]));
  for (const t of next) {
    const old = prev.get(t.uid);
    if (old) {
      t.occupants = old.occupants || [];
      t.state = old.state || 'clean';
      t.dirtySince = old.dirtySince ?? null;
      t.waiterUid = old.waiterUid ?? null;
      t.pendingOrders = old.pendingOrders || [];
      t.cleanProgress = old.cleanProgress || 0;
    }
    t.pendingOrders = t.pendingOrders || [];
  }
  state.sim.tables = next;
  state.layout.reach = layout.reach;
  state.layout.reachFromPass = layout.reachFromPass;
  return next;
}


/** 取得或建立餐廳內可站立的最近格（給員工／顧客用） */
export function nearestWalkable(layout, x, y, maxRadius = 6) {
  if (isWalkableTile(layout, x, y)) return { x, y };
  for (let r = 1; r <= maxRadius; r++) {
    for (let dx = -r; dx <= r; dx++) {
      for (let dy = -r; dy <= r; dy++) {
        if (Math.abs(dx) !== r && Math.abs(dy) !== r) continue;
        const nx = x + dx; const ny = y + dy;
        if (isWalkableTile(layout, nx, ny)) return { x: nx, y: ny };
      }
    }
  }
  return null;
}
