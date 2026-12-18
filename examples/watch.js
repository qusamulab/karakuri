// Star some values in Search and play a few turns first.
const ids = game.watched();
if (!ids.length) console.log("Star a value to start recording.");
for (const id of ids) {
  const readings = game.history(id);
  console.log(game.info(id).label, readings[0], "→", readings[readings.length - 1]);
}
