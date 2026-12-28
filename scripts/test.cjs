const assert = require("node:assert/strict"),
  graph = require("../src/main/assets/graph.js");
const g = graph([
  [
    [25, 121],
    [25, 121.01],
    [25.005, 121.005],
  ],
  [
    [4, 1, "", [0, 1]],
    [1, 1, "", [0, 2, 1]],
  ],
]);
assert.equal(g.solve(0, 1, 0).totals[4], 0);
assert.ok(g.solve(0, 1, 2).totals[4] > 0);
assert.equal(g.solve(1, 0, 0), null);
assert.equal(g.snap([0, 0]), -1);
global.loadCity = (i, data) => {
  const net = graph(data);
  assert.ok(net.ways.length > 100);
  if (i === 0) {
    const a = net.snap([25.04, 121.51]),
      b = net.snap([25.05, 121.53]);
    const rides = [0, 1, 2].map((p) => net.solve(a, b, p));
    console.log(rides.map((r) => r.totals.map(Math.round)));
    assert.ok(rides[0].distance >= rides[2].distance);
    assert.ok(rides[0].totals[4] < rides[2].totals[4]);
  }
};
for (let i = 0; i < 6; i++) require("../src/main/assets/city" + i + ".js");
