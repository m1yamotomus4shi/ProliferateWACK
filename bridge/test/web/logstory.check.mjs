// the log in short (table/logstory.js)
export default async ({ eq, page }) => {
  const { storyOf, names, poisonRows } = await page('table/logstory.js'), S = (...L) => storyOf(L.map(([k, t, x]) => ({ k, t, ...x })), 'Me'), T = s => s.rows.map(r => r.t + (r.d ? ` (${r.d})` : ''));
  eq('names', [names(['Elf']), names(['Elf', 'Elf', 'Bear']), names(['A', 'B', 'C', 'D', 'D'], 3)], ['Elf', 'Elf ×2 and Bear', 'A, B and 3 more']);
  const wipe = S(['quiet', 'Auto-passed: Nothing you can do'], ['land', 'Cara plays Island'], ['cast', 'Cara casts Blasphemous Act'], ['damage', 'Blasphemous Act deals 13 damage to Bello'], ['damage', 'Blasphemous Act deals 13 damage to Numa'],
    ['resolve', 'Blasphemous Act resolves', { d: 'Deals 13 damage to each creature' }], ['gone', 'Bello dies'], ['gone', 'Numa dies'], ['cast', 'Cara casts Dissipation Field'], ['resolve', 'Dissipation Field resolves']);
  eq('a board wipe', [wipe.lands, T(wipe)], [['Island'], ['Cara casts Blasphemous Act', 'Bello and Numa die', 'Cara casts Dissipation Field']]);
  const war = S(['other', 'Bob assigned Numa, Joraga Chieftain to attack Cara. Bob assigned Harald, King of Skemfar to attack You'], ['other', "You don't block Harald, King of Skemfar"], ['damage', 'Harald, King of Skemfar deals 3 combat damage to You'], ['damage', 'Numa, Joraga Chieftain deals 2 combat damage to Cara'], ['lifedown', 'You lose 3 life (34 → 31)'], ['lifedown', 'Cara loses 2 life (40 → 38)']);
  eq('attacks on two players, life with its cause', T(war), ['Bob attacks Cara with Numa, Joraga Chieftain', 'Bob attacks You with Harald, King of Skemfar', 'You: 34 → 31 life (Harald, King of Skemfar)', 'Cara: 40 → 38 life (Numa, Joraga Chieftain)']);
  eq('what is about you is marked', war.rows.map(r => r.me || 0), [0, 1, 1, 0]);
  eq('attackers join, casts join, your verbs', T(S(['cast', 'You cast Elf'], ['cast', 'You cast Elf'], ['cast', 'You cast Bear'], ['attack', '', { who: 'You', card: 'Elf', def: 'Bob' }], ['attack', '', { who: 'You', card: 'Bear', def: 'Bob' }])), ['You cast Elf ×2 and Bear', 'You attack Bob with Elf and Bear']);
  eq('life that went down and up again is one line', T(S(['lifedown', 'Bob loses 5 life (40 → 35)'], ['lifeup', 'Bob gains 7 life (35 → 42)'])), ['Bob: 40 → 42 life']);
  eq('chat, warnings, conceding and foretelling stay', T(S(['other', 'hello', { tag: 'Ann', note: 1 }], ['alert', 'You are out'], ['other', 'Bob has conceded'], ['other', 'Bob has foretold'], ['other', 'Bob scried 1 card'], ['trigger', 'Elf triggers'])), ['hello', 'You are out', 'Bob has conceded', 'Bob has foretold']);
  eq('dice in one line', T(S(['other', 'Cara rolled 18', { note: 1 }], ['other', 'You rolled 9', { note: 1 }])), ['Dice: Cara 18, You 9']);
  eq('a counter that did nothing says why', T(S(['other', "Path to Exile isn't countered: spells can't be countered (Lier, Disciple of the Drowned)", { tag: 'Info' }])), ["Path to Exile isn't countered: spells can't be countered (Lier, Disciple of the Drowned)"]);
  const poison = S(['damage', 'Glistener Elf deals 3 combat damage to You'], ['damage', 'Glistener Elf deals 1 combat damage to Bear']);
  eq('poison is not lost', poisonRows(poison, ['You', 'Bob'], 'Me').map(r => r.t), ['Glistener Elf deals 3 damage to You']);
};
