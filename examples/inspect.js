// Inspect every registered field without making any edits.
for (const id of game.ids()) {
  const field = game.info(id);
  console.log(field.label, field.value, field.type,
    field.frozen ? "[frozen]" : "");
}
console.log("Matching 120", game.find(120));
