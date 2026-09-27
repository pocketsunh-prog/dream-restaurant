// ============================================================================
// state.js — 狀態建立與遷移。狀態形狀即 docs/ARCHITECTURE.md §3 的契約。
// ============================================================================
import { DISHES, getDish } from '../data/dishes.js';
import { STAFF_POOL, staffById, makeCandidateList } from '../data/staff.js';
import { LOCATIONS, getLocation } from '../data/locations.js';
import { FURNITURE, furnitureById } from '../data/furniture.js';
import { defaultLayout, rebuildTables, findAutoPlace, refreshAllTableSetChairs, syncFootprints } from '../sim/build.js';
import { makeRng, newSeed } from './rng.js';
import { START_CASH, RATING_START, GRID_W, GRID_H, MENU_LIMIT, STAR_REQS, MAX_STARS } from './balance.js';

export const SAVE_VERSION = 4;

let uidCounter = 1;
export function nextUid(state) {
  state.uidSeq = (state.uidSeq || 1) + 1;
  return `u${state.uidSeq}`;
}

/* --------------------------------------------------------------- 資料挑選器 */

function firstDishBy(pred) {
  return DISHES.find(pred) || DISHES[0];
}

function pickFurniture(pred, fallbackCategory) {
  const direct = FURNITURE.find(pred);
  if (direct) return direct;
  const byCat = FURNITURE.find((f) => f.category === fallbackCategory);
  return byCat || FURNITURE[0];
}

function cheapestStaff(role) {
  const pool = STAFF_POOL.filter((s) => s.role === role);
  if (!pool.length) return STAFF_POOL[0];
  return pool.slice().sort((a, b) => (a.wage || 0) - (b.wage || 0))[0];
}

/* ------------------------------------------------------------------ 新遊戲 */

export function createNewGame(seed = newSeed(), opts = {}) {
  const rng = makeRng(seed);
  const location = getLocation('zhongli_xinming') || LOCATIONS[0];
  const layout = defaultLayout(location.id);
  layout.rev = 1;
  layout.items = [];

  // 頂級開局：17 張桌子（2／4／6／8 人混合，共 72 個座位）、頂級裝潢、全套防治設備
  // 座標以 26×17 網格為準（GRID_W / GRID_H）。格局：廚房左上（x1–8, y1–4）、
  // 出餐口 y=5（x=3/6）、廁所右上（x23–24, y1–2）、大門南牆 x=12。
  //
  // 桌子分三排（y=6–7 / 9–10 / 13–14），排與排之間留 1 格走道並共用椅子列。
  // 排椅子的順序是「北→東→南→西」，所以：
  //   - 2×2 的桌子下方那一排必須是「沒有其他桌子腳印」的走廊（否則只坐得到 2 人）；
  //   - 6 人桌要坐滿 6 人，正上方那一排還必須沒有別的桌子的椅子（否則只剩 4 人），
  //     因此兩張六人桌放在第 2 排、且正上方（x=1–2 / x=21–22）刻意留空。
  const premiumStarterItems = [
    // 廚房設備（左上）
    { typeId: 'kitchen_stove', x: 1, y: 1 },
    { typeId: 'kitchen_worktable', x: 3, y: 1 },
    { typeId: 'kitchen_dishwasher', x: 5, y: 2 },
    { typeId: 'fridge', x: 6, y: 2 },
    // 設備（牆面；equipment 可與其他壁掛裝飾共用牆格）
    { typeId: 'ac_unit', x: 0, y: 4 },
    { typeId: 'ceiling_lamp', x: 10, y: 0 },
    { typeId: 'stereo', x: 15, y: 0 },
    { typeId: 'cctv', x: 25, y: 4 },
    { typeId: 'infrared_sensor', x: 25, y: 5 },
    { typeId: 'fire_extinguisher', x: 0, y: 8 },
    { typeId: 'fire_system', x: 25, y: 8 },
    { typeId: 'security_host', x: 0, y: 9 },
    // 第 1 排：六人宴會桌 ×2（左右各一，正上方／正下方刻意留空以坐滿 6 人）＋4 人雅桌 ×4
    { typeId: 'table_set_6b', x: 1, y: 6 },
    { typeId: 'table_set_4b', x: 5, y: 6 },
    { typeId: 'table_set_4b', x: 9, y: 6 },
    { typeId: 'table_set_4b', x: 13, y: 6 },
    { typeId: 'table_set_4b', x: 17, y: 6 },
    { typeId: 'table_set_6b', x: 21, y: 6 },
    // 第 2 排：4 人雅桌 ×5、二人雅座 ×1
    { typeId: 'table_set_4b', x: 5, y: 9 },
    { typeId: 'table_set_4b', x: 9, y: 9 },
    { typeId: 'table_set_4b', x: 13, y: 9 },
    { typeId: 'table_set_4b', x: 17, y: 9 },
    { typeId: 'table_set_4b', x: 21, y: 9 },
    { typeId: 'table_set_2b', x: 23, y: 9 },
    // 第 3 排：八人宴會長桌 1（原四人雅桌的位置）＋ 4 人雅桌 ×3、二人雅座 ×2
    // table_set_8b 的腳印是 2 寬 × 3 高（x17–18, y13–15），椅子依「北 → 南 → 西 → 東」配位：
    //   北 (17,12)(18,12)、南 (17,15)(18,15)、西 (16,13)(16,14)(16,15)、東 (19,13)(19,14)(19,15)
    // 其中北側／西側各兩格就能坐滿 8 人；x=19 仍是走道、x=20–22 留給下方的吧台，
    // 所以搬動這張桌子時請用 node tools/_layout-check.mjs 確認「8 個座位都連通大門與出餐口」。
    { typeId: 'table_set_4b', x: 5, y: 13 },
    { typeId: 'table_set_4b', x: 9, y: 13 },
    { typeId: 'table_set_4b', x: 13, y: 13 },
    { typeId: 'table_set_8b', x: 17, y: 13 },
    { typeId: 'table_set_2b', x: 23, y: 13 },
    // 櫃台與大型裝飾（避開桌椅腳印）
    { typeId: 'counter_bar', x: 21, y: 15 },
    { typeId: 'restroom_toilet', x: 23, y: 1 },
    { typeId: 'restroom_sink', x: 24, y: 1 },
    { typeId: 'fountain_small', x: 23, y: 6 },
    { typeId: 'jukebox', x: 3, y: 15 },
    { typeId: 'neon_sign', x: 0, y: 12 },
    { typeId: 'painting_landscape', x: 0, y: 2 },
    { typeId: 'photo_wall', x: 25, y: 2 },
    { typeId: 'lantern_row', x: 14, y: 15 },
    { typeId: 'carpet_red', x: 18, y: 11 }
  ];

  const state = {
    version: SAVE_VERSION,
    seed,
    rng: rng.getState(),
    day: 1,
    minute: 9 * 60,
    minuteFloat: 9 * 60,
    absMinute: 9 * 60,   // 單調遞增（不隨跨日歸零），所有計時比較都用它
    speed: 1,
    phase: 'build',
    locationId: location.id,
    stars: 1,
    fame: 6,
    cash: START_CASH,
    uidSeq: 1,
    reputation: { community: RATING_START, outside: RATING_START },
    settings: {
      // 畫面特效開關（玩家可在「環境設定」即時切換；繪圖層讀 view.fx）
      fx: { pools: true, shadows: false, ao: false, vignette: false, outsideShade: false, shafts: false },
      openMinute: 11 * 60,
      closeMinute: 23 * 60,
      acTemp: 24,
      music: 'lazy',
      openDays: [true, true, true, true, true, true, true],
      wallColor: '#c9a26b',
      floorColor: '#8c6a44',
      // 和柄の床材／壁紙（assets/wagara-atlas.png の柄 id。null = 純色）
      wallMat: null,
      floorMat: null
    },
    menu: [],
    stock: {},
    store: {},
    suppliers: [],
    staff: [],
    candidates: [],
    layout: {
      gridW: GRID_W,
      gridH: GRID_H,
      tiles: layout.tiles,
      items: layout.items,
      door: layout.door,
      outside: layout.outside,
      kitchenTiles: layout.kitchenTiles,
      passTiles: layout.passTiles,
      restroomTiles: layout.restroomTiles,
      sidewalk: layout.sidewalk,
      rev: 1
    },
    kitchen: { stove: 5, fridge: 5, prep: 5 },   // 廚房設備等級（開局直接滿級）
    sim: {
      customers: [],
      walkers: [],
      tables: [],
      tasks: [],
      kitchen: [],
      pass: [],
      complaintLog: [],
      servedLog: [],
      lureBoost: 0,
      lureDecayMinute: 0,
      activeEvents: [],
      trafficMul: 1,
      supplierPriceMul: 1,
      dirt: { floor: 0, restroom: 0 },
      equipBroken: { ac: false, stove: false, fridge: false },
      spawnAccumulator: 0,
      weather: 'sunny',
      eventTimer: 180,
      todayDishScores: [],
      todayValueScores: [],
      todayMoods: [],
      customersSpawned: 0,
      customersLost: 0,
      lureClicks: 0
    },
    stats: {
      today: emptyToday(),
      history: [],
      weekly: [],
      magazine: { rank: {}, lastSettleDay: 0, bestTotalRank: null, firstPlaceWeeks: 0 },
      ratingsScore: { taste: 0, service: 0, decor: 0, price: 0, popularity: 0 }
    },
    flags: {
      tutorialDone: false,
      annualAward: false,
      secretUnlocked: false,
      warnedWeek: 0,
      negativeCashDays: 0,
      starHistory: [1],
      annualStartDay: 0
    },
    uiQueue: [],
    log: []
  };

  // 擺放頂級開局傢俱（不扣現金，直接配置）
  for (const spot of premiumStarterItems) {
    const def = furnitureById(spot.typeId);
    if (!def) continue;
    state.layout.items.push({
      uid: 'init_' + premiumStarterItems.indexOf(spot),
      typeId: spot.typeId,
      x: spot.x, y: spot.y,
      w: def.w || 1, h: def.h || 1,
      rot: 0, durability: 100, broken: false
    });
  }

  // 開局桌椅套組：椅子是桌子自己的資料（item.chairs），不再另外產生品項。
  // 先同步旋轉後的腳印，否則配椅子時會用到錯誤的佔用範圍。
  syncFootprints(state.layout);
  refreshAllTableSetChairs(state.layout);

  // 開局基本裝潢：讓新店面看起來像間餐廳（燈具也會產生夜間光池）
  const decorPlan = ['ceiling_lamp', 'ceiling_lamp', 'pot_plant', 'flower_stand', 'jukebox', 'aquarium', 'carpet_red'];
  for (const id of decorPlan) {
    const def = furnitureById(id) || FURNITURE.find((f) => f.category === 'decor' && !f.blocks);
    if (!def) continue;
    const spot = findAutoPlace(state.layout, def.id);
    if (!spot) continue;
    state.layout.items.push({
      uid: nextUid(state),
      typeId: def.id,
      x: spot.x,
      y: spot.y,
      w: def.w || 1,
      h: def.h || 1,
      rot: 0,
      durability: 100,
      broken: false
    });
  }

  // 開局菜單：原作前期最強的漢堡牛肉餅 + 蛋包飯 + 紅茶
  const starterDishes = [
    getDish('hamburg_steak') || firstDishBy((d) => d.category === 'staple'),
    DISHES.find((d) => d.name.includes('蛋包飯')) || DISHES.find((d) => d.category === 'staple' && d.id !== 'hamburg_steak'),
    DISHES.find((d) => d.name.includes('紅茶')) || DISHES.find((d) => d.category === 'drink')
  ].filter(Boolean);

  const seen = new Set();
  for (const dish of starterDishes) {
    if (seen.has(dish.id)) continue;
    seen.add(dish.id);
    state.menu.push({
      dishId: dish.id,
      price: Math.round((dish.expectedPrice || (dish.baseCost || 20) * 7) * 1.0),
      grade: dish.gradeDefault ?? 50,
      taste: dish.tasteDefault ?? 50,
      portion: dish.portionDefault ?? 50,
      cookTime: dish.cookTimeDefault ?? 25,
      active: true,
      sold: 0
    });
    state.stock[dish.id] = 60;
    state.store[dish.id] = 0;
  }

  // 開局員工：兩位服務生、一位廚師（原作要自己招募，這裡給基本班底）
  const startWaiters = STAFF_POOL.filter((s) => s.role === 'waiter')
    .sort((a, b) => (a.wage || 0) - (b.wage || 0)).slice(0, 2);
  const startChef = cheapestStaff('chef');
  for (const person of [...startWaiters, startChef]) {
    if (!person) continue;
    state.staff.push(makeStaffEntry(state, person, person.initWage || person.wage || 2));
  }
  // 第一位服務生負責帶位／點餐／送餐／收桌／掃廁所（原作要玩家自己指派）
  for (const st of state.staff.filter((s) => s.role === 'waiter')) {
    st.duties = { escort: true, serve: true, order: true, bus: true, cleanRestroom: true, cleanFloor: false, cashier: false };
    st.shift = { start: 10 * 60, end: 23 * 60 };
  }

  state.candidates = safeCandidates(1, 5, rng);

  const weatherRoll = makeRng(seed ^ 0x5f3a);
  state.sim.weather = rollWeather(location, weatherRoll);
  state.sim.trafficMul = 1;

  rebuildTables(state);
  layout.rev = (layout.rev || 1) + 1;
  state.layout.rev = layout.rev;
  syncMenuLimitNote(state);
  return state;
}

function safeCandidates(day, count, rng) {
  try {
    const list = makeCandidateList(day, count, rng);
    if (Array.isArray(list) && list.length) return list;
  } catch (err) {
    console.warn('[state] makeCandidateList 失敗，改用備援名單', err);
  }
  // 備援：直接從員工池取
  return STAFF_POOL.slice(0, count).map((s, i) => ({
    candidateId: `c_fallback_${i}_${s.id}`,
    staffId: s.id,
    askWage: s.initWage || s.wage || 2
  }));
}

const WEATHER_MAP = {
  sunny: ['sunny'], cloudy: ['cloudy'], rain: ['rain'], storm: ['storm'], cold: ['cold'], heat: ['heat']
};

export function rollWeather(location, rng) {
  const weights = location?.weatherWeights || { sunny: 0.4, cloudy: 0.25, rain: 0.2, storm: 0.05, cold: 0.05, heat: 0.05 };
  const entries = Object.entries(weights).map(([v, w]) => ({ v, w }));
  const picked = rng.weighted ? rng.weighted(entries) : entries[0].v;
  return WEATHER_MAP[picked] ? picked : 'sunny';
}

export function makeStaffEntry(state, person, wage) {
  return {
    uid: nextUid(state),
    staffId: person.id,
    name: person.name,
    role: person.role,
    wage: Math.max(1, Math.round(wage)),
    hireDay: state.day,
    shift: { start: 10 * 60, end: 23 * 60 },
    duties: { escort: true, serve: true, order: true, bus: true, cleanRestroom: false, cleanFloor: false, cashier: false },
    fatigue: 0,
    mood: 70,
    specialty: person.specialty || 'all',
    speedMod: 1,
    working: false,
    hoursToday: 0,
    x: 0,
    y: 0,
    dir: 'S',
    frame: 0,
    path: [],
    pathIndex: 0,
    task: null,
    state: 'idle',
    restTimer: 0,
    appearance: person.portrait ? { ...person.portrait } : { hair: '#2b1b12', skin: '#f0c9a0', shirt: '#3a6ea5', hat: 0 }
  };
}

export function emptyToday() {
  return {
    revenue: 0, spend: 0, tips: 0, wages: 0, rent: 0, utilities: 0, inventory: 0, repairs: 0,
    guests: 0, parties: 0, served: 0, angry: 0, noBigTable: 0, waitSum: 0, waitCount: 0, moodSum: 0, moodCount: 0,
    complaints: {}, weather: 'sunny', decorations: 0
  };
}

function syncMenuLimitNote(state) {
  state.menuLimit = MENU_LIMIT[state.stars] || 99;
}

export function menuLimitFor(stars) {
  return MENU_LIMIT[Math.max(1, Math.min(MAX_STARS, Math.round(Number(stars) || 1)))] || 99;
}

export function starsRequirement(star) {
  const s = Math.max(1, Math.min(MAX_STARS, Math.round(Number(star) || 1)));
  return STAR_REQS[s] || STAR_REQS[MAX_STARS];
}

/**
 * 舊存檔的桌椅遷移：把獨立的 chair_* 品項折進母桌，並把 table_* 換成 table_set_*。
 *
 * 認領順序（三種欄位都吃，因為舊資料三種都出現過）：
 *   chair.chairFor → chair.tableUid → 母桌記錄的 chairUids
 * 折進去的椅子會依「北 → 南 → 西 → 東」排序後寫成 item.chairs，
 * 這樣座位的順序和舊版 autoPlaceChairs 一致（同一個桌子拿到同一組座位）。
 * 認不到母桌的孤兒椅直接移除。
 */
const TABLE_ID_MAP = {
  table_set_2a: 'table_set_2a', table_set_4a: 'table_set_4a', table_set_6a: 'table_set_6a',
  table_set_2b: 'table_set_2b', table_set_4b: 'table_set_4b', table_set_6b: 'table_set_6b',
  table_set_8b: 'table_set_8b'
};

export function mergeChairItemsIntoTableSets(items) {
  const list = Array.isArray(items) ? items.filter(Boolean) : [];
  const isChairDef = (it) => String(it?.typeId || '').indexOf('chair_') === 0 || it?.typeId === 'chair';
  // 1. 桌子換 id
  for (const it of list) {
    const mapped = TABLE_ID_MAP[it.typeId];
    if (mapped) it.typeId = mapped;
  }
  // 2. 沒有椅子資料的桌子補上空的清單（新版一律由 item.chairs 帶座位）
  const tables = list.filter((it) => furnitureById(it.typeId)?.category === 'table');
  for (const t of tables) if (!Array.isArray(t.chairs)) t.chairs = [];
  // 3. 椅子折進母桌
  const chairItems = list.filter(isChairDef);
  if (chairItems.length) {
    const byUid = new Map(list.map((it) => [it.uid, it]));
    const keep = [];
    for (const c of chairItems) {
      let owner = c.chairFor || c.tableUid || null;
      if (!owner) {
        for (const t of tables) {
          if (Array.isArray(t.chairUids) && t.chairUids.indexOf(c.uid) >= 0) { owner = t.uid; break; }
        }
      }
      const table = owner ? byUid.get(owner) : null;
      if (table && Array.isArray(table.chairs)) {
        table.chairs.push({ x: c.x, y: c.y, facing: c.facing || c.dir || '' });
      }
      // 認不到母桌 → 不保留（孤兒椅）
    }
    for (const it of list) {
      if (!isChairDef(it)) keep.push(it);
      delete it.chairUids;
    }
    // 座位順序：沿用舊版 autoPlaceChairs 的方向優先序，使座位與舊存檔一致
    for (const t of tables) if (t.chairs.length) t.chairs = sortChairsAroundTable(t);
    return keep;
  }
  for (const it of list) delete it.chairUids;
  return list;
}

/** 舊存檔的椅子排序：北 → 南 → 西 → 東（同 autoPlaceChairs 的候選位順序） */
function sortChairsAroundTable(table) {
  const rank = (c) => {
    const dx = c.x - (table.x + (table.w || 1) / 2);
    const dy = c.y - (table.y + (table.h || 1) / 2);
    if (Math.abs(dy) >= Math.abs(dx)) return dy < 0 ? 0 : 1;   // 北、南
    return dx < 0 ? 2 : 3;                                      // 西、東
  };
  return [...table.chairs].sort((a, b) => rank(a) - rank(b) || a.x - b.x || a.y - b.y);
}

/** 遷移舊存檔 */
export function migrate(raw) {
  if (!raw || typeof raw !== 'object') return null;
  const s = raw;
  s.version = s.version || 1;
  s.sim = s.sim || {};
  s.kitchen = { stove: 1, fridge: 1, prep: 1, ...(s.kitchen || {}) };
  s.sim.customers = s.sim.customers || [];
  s.sim.walkers = s.sim.walkers || [];
  s.sim.tables = s.sim.tables || [];
  s.sim.tasks = s.sim.tasks || [];
  s.sim.kitchen = s.sim.kitchen || [];
  s.sim.pass = s.sim.pass || [];
  s.sim.complaintLog = s.sim.complaintLog || [];
  s.sim.servedLog = s.sim.servedLog || [];
  s.sim.activeEvents = s.sim.activeEvents || [];
  s.sim.dirt = s.sim.dirt || { floor: 0, restroom: 0 };
  s.sim.equipBroken = s.sim.equipBroken || { ac: false, stove: false, fridge: false };
  s.sim.trafficMul = s.sim.trafficMul ?? 1;
  s.sim.supplierPriceMul = s.sim.supplierPriceMul ?? 1;
  s.sim.lureBoost = s.sim.lureBoost ?? 0;
  s.sim.weather = s.sim.weather || 'sunny';
  s.stats = s.stats || {};
  s.stats.today = { ...emptyToday(), ...(s.stats.today || {}) };
  s.stats.history = s.stats.history || [];
  s.stats.weekly = s.stats.weekly || [];
  s.stats.magazine = s.stats.magazine || { rank: {}, lastSettleDay: 0 };
  s.flags = s.flags || { tutorialDone: false, annualAward: false, secretUnlocked: false, negativeCashDays: 0 };
  s.flags.negativeCashDays = s.flags.negativeCashDays || 0;
  // v4：星級上限由 5 提高到 7（見 src/core/balance.js#MAX_STARS），
  // 舊存檔不可能超過 5 星，這裡只做防禦性的夾取。
  s.stars = Math.max(1, Math.min(MAX_STARS, Math.round(Number(s.stars) || 1)));
  s.uiQueue = s.uiQueue || [];
  s.log = s.log || [];
  s.suppliers = s.suppliers || [];
  s.stock = s.stock || {};
  s.store = s.store || {};
  s.menu = s.menu || [];
  s.staff = s.staff || [];
  s.candidates = s.candidates || [];
  s.uidSeq = s.uidSeq || 1000;
  s.layout = s.layout || {};
  s.layout.items = s.layout.items || [];
  s.layout.rev = s.layout.rev || 1;
  // v5：桌椅合併成單一套組品項（table_set_*）。
  //   * 舊的 table_* id 換成對應的 table_set_*；
  //   * 舊的獨立 chair_* 品項折進母桌的座位清單後移除（母桌靠 chairFor / tableUid /
  //     chairUids 其中一種欄位認領自己的椅子）；
  //   * 認不到母桌的孤兒椅直接丟掉，免得留下隱形佔位。
  s.layout.items = mergeChairItemsIntoTableSets(s.layout.items);
  s.settings = s.settings || {};
  s.settings.fx = { pools: true, shadows: false, ao: false, vignette: false, outsideShade: false, shafts: false, ...(s.settings.fx || {}) };
  s.minuteFloat = s.minuteFloat ?? s.minute ?? 540;
  s.absMinute = s.absMinute ?? ((s.day || 1) * 1440 + s.minuteFloat);
  s.version = SAVE_VERSION;
  return s;
}

export function pushLog(state, text, kind = 'info') {
  state.log.push({ day: state.day, minute: Math.floor(state.minute), text, kind });
  if (state.log.length > 200) state.log.splice(0, state.log.length - 200);
}
