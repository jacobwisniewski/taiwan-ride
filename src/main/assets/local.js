let network,
  profile = 0,
  showRoads = true;
const canvas = L.DomUtil.create(
  "canvas",
  "leaflet-zoom-hide",
  m.getPane("overlayPane"),
);
canvas.style.pointerEvents = "none";
function paint() {
  const size = m.getSize(),
    ctx = canvas.getContext("2d");
  canvas.width = size.x * 2;
  canvas.height = size.y * 2;
  ctx.scale(2, 2);
  L.DomUtil.setPosition(canvas, m.containerPointToLayerPoint([0, 0]));
  if (!network || !showRoads) return;
  const { nodes, ways } = network;
  const xy = nodes.map((p) => m.latLngToContainerPoint(p));
  ctx.lineCap = "round";
  ctx.globalAlpha = points.length === 2 ? 0.21 : 0.77;
  ctx.lineWidth = m.getZoom() < 14 ? 1.1 : m.getZoom() < 16 ? 2 : 3;
  for (let k = 4; k; k--) {
    ctx.strokeStyle = colors[k];
    ctx.beginPath();
    for (const [level, , , ids] of ways) {
      if (level !== k) continue;
      if (m.getZoom() < 13 && k === 2) continue;
      const a = xy[ids[0]];
      ctx.moveTo(a.x, a.y);
      for (let j = 1; j < ids.length; j++) {
        const p = xy[ids[j]];
        ctx.lineTo(p.x, p.y);
      }
    }
    ctx.stroke();
  }
}
m.on("moveend resize", paint);
function loadCity(i, data) {
  if (i !== $("city").selectedIndex) return;
  network = graph(data);
  $("status").textContent = "離線路網 · " + data[2];
  paint();
}
function switchCity() {
  network = null;
  paint();
  $("status").textContent = "載入中…";
  const tag = document.createElement("script");
  tag.src = "city" + $("city").selectedIndex + ".js";
  tag.onerror = () => ($("status").textContent = "無離線資料");
  document.body.appendChild(tag);
}
function localRoute() {
  const [a, b] = points.map((p) => network.snap([p.lat, p.lng]));
  if (a < 0 || b < 0 || a === b)
    return say("請重新選點", "請在彩色路網內選擇兩個不同的地點。");
  const result = network.solve(a, b, profile);
  if (!result) return say("路網未連通", "請更改端點，或使用線上導航。");
  const { legs, totals, distance } = result;
  const path = [legs[0][0], ...legs.map((l) => l[1])];
  const base = L.polyline(path, { weight: 10, color: "#fff" }).addTo(route);
  let last;
  for (const [p, q, k, name] of legs) {
    if (last && last.k === k && last.name === name) last.line.addLatLng(q);
    else
      last = {
        k,
        name,
        line: L.polyline([p, q], { weight: 6, color: colors[k] })
          .addTo(route)
          .bindPopup(
            Object.assign(document.createElement("span"), {
              textContent: (name || "自行車路線") + " · " + levels[k],
            }),
          ),
      };
  }
  say(
    (distance / 1000).toFixed(2) +
      " km　" +
      Math.ceil(distance / 250) +
      " 分鐘",
    "以 15 km/h 估算 · 高壓力 " +
      Math.round(totals[4]) +
      " m · 未計入路口與即時車流",
  );
  const bar = document.createElement("div");
  bar.className = "bar";
  const key = document.createElement("div");
  key.className = "key";
  for (let k = 1; k <= 4; k++) {
    const pct = (totals[k] / distance) * 100;
    bar.insertAdjacentHTML(
      "beforeend",
      '<i style="background:' + colors[k] + ";width:" + pct + '%"></i>',
    );
    key.insertAdjacentHTML(
      "beforeend",
      "<div>" +
        levels[k] +
        " " +
        pct.toFixed(1) +
        "%<br>" +
        Math.round(totals[k]) +
        " m</div>",
    );
  }
  $("steps").append(bar, key);
  m.fitBounds(base.getBounds(), { padding: [32, 32], maxZoom: 17 });
  paint();
}
$("layer").onclick = () => {
  showRoads = !showRoads;
  $("layer").classList.toggle("active", showRoads);
  paint();
};
$("offline").onclick = () => {
  if (m.hasLayer(tiles)) tiles.remove();
  else tiles.addTo(m);
  $("offline").textContent = m.hasLayer(tiles) ? "關閉底圖" : "開啟底圖";
};
switchCity();
new ResizeObserver(() => m.invalidateSize({ pan: false })).observe($("map"));
function replay(list) {
  reset();
  for (const latlng of list) m.fire("click", { latlng });
}
$("reverse").onclick = () => {
  if (points.length === 2) replay([...points].reverse());
};
$("undo").onclick = () => replay(points.slice(0, -1));
