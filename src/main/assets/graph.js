const weights = [
  [0, 1, 1.25, 5, 18],
  [0, 1, 1.1, 1.7, 3],
  [0, 1, 1, 1, 1],
];
function metres(a, b) {
  return Math.hypot(
    (a[0] - b[0]) * 111200,
    (a[1] - b[1]) * 111200 * Math.cos((a[0] * Math.PI) / 180),
  );
}
function graph([nodes, ways, date]) {
  const adj = nodes.map(() => []);
  for (const [level, one, name, ids] of ways) {
    for (let i = 1; i < ids.length; i++) {
      const a = ids[i - 1],
        b = ids[i],
        d = metres(nodes[a], nodes[b]);
      adj[a].push([b, d, level, name]);
      if (!one) adj[b].push([a, d, level, name]);
    }
  }
  function snap(p) {
    let best = 180,
      id = -1;
    nodes.forEach((q, i) => {
      const d = metres(p, q);
      if (d < best) {
        best = d;
        id = i;
      }
    });
    return id;
  }
  function solve(start, end, profile) {
    const cost = new Float64Array(nodes.length).fill(Infinity),
      prev = [],
      heap = [[0, start]];
    cost[start] = 0;
    while (heap.length) {
      const [value, u] = heap[0],
        tail = heap.pop();
      if (heap.length) {
        let i = 0;
        while (i * 2 + 1 < heap.length) {
          let j = i * 2 + 1;
          if (heap[j + 1]?.[0] < heap[j][0]) j++;
          if (heap[j][0] >= tail[0]) break;
          heap[i] = heap[j];
          i = j;
        }
        heap[i] = tail;
      }
      if (u === end) break;
      if (value > cost[u]) continue;
      for (const [v, d, k, name] of adj[u]) {
        const next = value + d * weights[profile][k];
        if (next >= cost[v]) continue;
        cost[v] = next;
        prev[v] = [u, d, k, name];
        let i = heap.length;
        while (i > 0 && heap[(i - 1) >> 1][0] > next) {
          heap[i] = heap[(i - 1) >> 1];
          i = (i - 1) >> 1;
        }
        heap[i] = [next, v];
      }
    }
    if (!prev[end]) return null;
    const legs = [],
      totals = [0, 0, 0, 0, 0];
    for (let v = end; v !== start;) {
      const [u, d, k, name] = prev[v];
      totals[k] += d;
      legs.push([nodes[u], nodes[v], k, name]);
      v = u;
    }
    return {
      legs: legs.reverse(),
      totals,
      distance: totals.reduce((a, b) => a + b),
    };
  }
  return { nodes, ways, date, snap, solve };
}
if (typeof module !== "undefined") module.exports = graph;
