// Release every freeze in one undoable edit.
for (const id of game.ids()) {
  if (game.info(id).frozen) {
    game.freeze(id, false);
    console.log("Unfroze", id);
  }
}
