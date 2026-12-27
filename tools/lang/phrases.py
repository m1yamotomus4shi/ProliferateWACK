#!/usr/bin/env python3
"""Proliferate fork: the small phrases the rules engine builds from parts ("another target creature you control",
"Sacrifice an artifact"), in Spanish, as lines for app.txt. python3 tools/lang/phrases.py > phrases. GPL-3.0-or-later."""
# noun: (English one, many, Spanish one, many, feminine)
N = [('creature', 'creatures', 'criatura', 'criaturas', 1), ('artifact', 'artifacts', 'artefacto', 'artefactos', 0), ('enchantment', 'enchantments', 'encantamiento', 'encantamientos', 0),
     ('land', 'lands', 'tierra', 'tierras', 1), ('permanent', 'permanents', 'permanente', 'permanentes', 0), ('planeswalker', 'planeswalkers', 'planeswalker', 'planeswalkers', 0),
     ('card', 'cards', 'carta', 'cartas', 1), ('spell', 'spells', 'hechizo', 'hechizos', 0), ('instant', 'instants', 'instantáneo', 'instantáneos', 0), ('sorcery', 'sorceries', 'conjuro', 'conjuros', 0),
     ('token', 'tokens', 'ficha', 'fichas', 1), ('player', 'players', 'jugador', 'jugadores', 0), ('opponent', 'opponents', 'oponente', 'oponentes', 0), ('ability', 'abilities', 'habilidad', 'habilidades', 1),
     ('basic land', 'basic lands', 'tierra básica', 'tierras básicas', 1), ('nonland permanent', 'nonland permanents', 'permanente que no sea tierra', 'permanentes que no sean tierra', 0),
     ('artifact creature', 'artifact creatures', 'criatura artefacto', 'criaturas artefacto', 1), ('creature token', 'creature tokens', 'ficha de criatura', 'fichas de criatura', 1),
     ('attacking creature', 'attacking creatures', 'criatura atacante', 'criaturas atacantes', 1), ('blocking creature', 'blocking creatures', 'criatura bloqueadora', 'criaturas bloqueadoras', 1),
     ('legendary creature', 'legendary creatures', 'criatura legendaria', 'criaturas legendarias', 1), ('commander', 'commanders', 'comandante', 'comandantes', 0),
     ('creature card', 'creature cards', 'carta de criatura', 'cartas de criatura', 1), ('land card', 'land cards', 'carta de tierra', 'cartas de tierra', 1), ('basic land card', 'basic land cards', 'carta de tierra básica', 'cartas de tierra básica', 1),
     ('artifact card', 'artifact cards', 'carta de artefacto', 'cartas de artefacto', 1), ('enchantment card', 'enchantment cards', 'carta de encantamiento', 'cartas de encantamiento', 1),
     ('instant card', 'instant cards', 'carta de instantáneo', 'cartas de instantáneo', 1), ('sorcery card', 'sorcery cards', 'carta de conjuro', 'cartas de conjuro', 1), ('nonland card', 'nonland cards', 'carta que no sea tierra', 'cartas que no sean tierra', 1),
     ('noncreature spell', 'noncreature spells', 'hechizo que no sea de criatura', 'hechizos que no sean de criatura', 0), ('creature spell', 'creature spells', 'hechizo de criatura', 'hechizos de criatura', 0),
     ('counter', 'counters', 'contador', 'contadores', 0), ('Equipment', 'Equipment', 'Equipo', 'Equipos', 0), ('Aura', 'Auras', 'Aura', 'Auras', 1), ('Vehicle', 'Vehicles', 'Vehículo', 'Vehículos', 0)]
WHERE = [('', ''), (' you control', ' que controlas'), (" you don't control", ' que no controlas'), (' an opponent controls', ' que controla un oponente'), (' from your hand', ' de tu mano'), (' from your graveyard', ' de tu cementerio'), (' in your graveyard', ' de tu cementerio')]
OBJECTS = {'creature', 'artifact', 'enchantment', 'land', 'permanent', 'nonland permanent', 'planeswalker', 'token', 'artifact creature', 'creature token', 'legendary creature', 'basic land', 'Equipment', 'Aura', 'Vehicle'}
VERBS = [('Sacrifice', 'Sacrificar', 'sacrificar'), ('Destroy', 'Destruir', 'destruir'), ('Exile', 'Exiliar', 'exiliar'), ('Discard', 'Descartar', 'descartar'), ('Untap', 'Enderezar', 'enderezar'), ('Copy', 'Copiar', 'copiar'),
         ('Counter', 'Contrarrestar', 'contrarrestar'), ('Reveal', 'Mostrar', 'mostrar'), ('Return', 'Regresar', 'regresar'), ('Create', 'Crear', 'crear'), ('Goad', 'Hostigar', 'hostigar'), ('Choose', 'Elige', 'elige'), ('Choose a', None, None)]
out = {}
def put(k, v):
    out.setdefault(k, v)
    out.setdefault(k[0].upper() + k[1:], v[0].upper() + v[1:])
for one, many, s, p, f in N:
    a = 'an' if one[0].lower() in 'aeiou' else 'a'
    un, otro, este, todos, ningun, dos = ('una', 'otra', 'esta', 'todas las', 'ninguna', 'esas') if f else ('un', 'otro', 'este', 'todos los', 'ningún', 'esos')
    places = [w for w in WHERE if not w[0] or ('hand' in w[0] or 'graveyard' in w[0]) == ('card' in one)] if one in OBJECTS or 'card' in one else WHERE[:1]
    put(one, s); put(many, p)
    for we, ws in places:
        put(f'{a} {one}{we}', f'{un} {s}{ws}'); put(f'another {one}{we}', f'{otro} {s}{ws}'); put(f'this {one}{we}', f'{este} {s}{ws}'); put(f'that {one}{we}', f'{"esa" if f else "ese"} {s}{ws}')
        put(f'target {one}{we}', f'{s} objetivo{ws}'); put(f'another target {one}{we}', f'{otro} {s} objetivo{ws}'); put(f'each {one}{we}', f'cada {s}{ws}'); put(f'all {many}{we}', f'{todos} {p}{ws}')
        put(f'up to one target {one}{we}', f'hasta {un} {s} objetivo{ws}'); put(f'any {one}{we}', f'cualquier {s}{ws}'); put(f'one {one}{we}', f'{un} {s}{ws}')
        for n, m in (('two', 'dos'), ('three', 'tres'), ('four', 'cuatro'), ('five', 'cinco')): put(f'{n} {many}{we}', f'{m} {p}{ws}'); put(f'{n} target {many}{we}', f'{m} {p} objetivo{ws}')
        if we: put(f'{one}{we}', f'{s}{ws}'); put(f'{many}{we}', f'{p}{ws}')
        put(f'other {many}{we}', f'{"otras" if f else "otros"} {p}{ws}'); put(f'any number of {many}{we}', f'cualquier cantidad de {p}{ws}')
        put(f'%1 {many}{we}', f'%1 {p}{ws}'); put(f'%1 target {many}{we}', f'%1 {p} objetivo{ws}'); put(f'up to %1 {many}{we}', f'hasta %1 {p}{ws}'); put(f'up to %1 target {many}{we}', f'hasta %1 {p} objetivo{ws}')
for e, C, l in VERBS:
    if C: put(f'{e} %1', f'{C} %1')
print('\n'.join(f'{k}\t{v}' for k, v in out.items()))
