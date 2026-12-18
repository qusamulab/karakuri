/** Global bindings available inside a karakuri script. Use ES2020 for BigInt. */
type GameValue = number | bigint | string | boolean;
type GameKind = "INT" | "LONG" | "FLOAT" | "DOUBLE" | "BOOLEAN" | "STRING";
interface GameField {
    id: string;
    label: string;
    type: GameKind;
    min: string;
    max: string;
    frozen: boolean;
    value: GameValue;
}
interface KarakuriGame {
    readonly event: "manual" | "timer" | `change:${string}` | `action:${string}`;
    ids(): string[];
    watched(): string[];
    get(id: string): GameValue;
    info(id: string): GameField;
    history(id: string): GameValue[];
    find(value: GameValue): string[];
    set(id: string, value: GameValue): GameValue;
    add(id: string, amount: number | bigint): number | bigint;
    freeze(id: string, on?: boolean): void;
}
interface KarakuriUI {
    text(label: string): void;
    meter(label: string, value: number, max?: number): void;
    button(label: string, id: string, value: GameValue): void;
}
declare const game: Readonly<KarakuriGame>;
declare const ui: Readonly<KarakuriUI>;
interface Console { log(...values: unknown[]): void; }
declare var console: Console;
