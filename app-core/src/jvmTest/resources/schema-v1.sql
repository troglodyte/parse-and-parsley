CREATE TABLE IngredientGroup (
    id TEXT NOT NULL PRIMARY KEY,
    recipeId TEXT NOT NULL,
    position INTEGER NOT NULL,
    name TEXT,
    updatedAt INTEGER NOT NULL
);
CREATE INDEX IngredientGroup_recipe ON IngredientGroup(recipeId);
CREATE TABLE Ingredient (
    id TEXT NOT NULL PRIMARY KEY,
    groupId TEXT NOT NULL,
    recipeId TEXT NOT NULL,
    position INTEGER NOT NULL,
    raw TEXT NOT NULL,
    quantityMin REAL,
    quantityMax REAL,
    unit TEXT,
    name TEXT,
    preparation TEXT,
    category TEXT,
    updatedAt INTEGER NOT NULL
);
CREATE INDEX Ingredient_recipe ON Ingredient(recipeId);
CREATE TABLE Step (
    id TEXT NOT NULL PRIMARY KEY,
    recipeId TEXT NOT NULL,
    position INTEGER NOT NULL,
    text TEXT NOT NULL,
    updatedAt INTEGER NOT NULL
);
CREATE INDEX Step_recipe ON Step(recipeId);
CREATE TABLE CookedEvent (
    id TEXT NOT NULL PRIMARY KEY,
    recipeId TEXT NOT NULL,
    cookedAt INTEGER NOT NULL,
    note TEXT,
    updatedAt INTEGER NOT NULL
);
CREATE INDEX CookedEvent_recipe ON CookedEvent(recipeId);
CREATE TABLE ImportRecord (
    id TEXT NOT NULL PRIMARY KEY,
    recipeId TEXT NOT NULL,
    kind TEXT NOT NULL,
    sourceUrl TEXT,
    snapshotText TEXT,
    -- relative paths under the image store, one per line
    snapshotFiles TEXT NOT NULL DEFAULT '',
    createdAt INTEGER NOT NULL,
    updatedAt INTEGER NOT NULL
);
CREATE INDEX ImportRecord_recipe ON ImportRecord(recipeId);
CREATE TABLE Recipe (
    id TEXT NOT NULL PRIMARY KEY,
    title TEXT NOT NULL,
    sourceUrl TEXT,
    sourceKind TEXT NOT NULL,
    provenance TEXT NOT NULL,
    attribution TEXT,
    yield TEXT,
    prepTime TEXT,
    cookTime TEXT,
    totalTime TEXT,
    description TEXT,
    heroImage TEXT,
    rating INTEGER NOT NULL DEFAULT 0,
    notes TEXT NOT NULL DEFAULT '',
    archived INTEGER NOT NULL DEFAULT 0,
    createdAt INTEGER NOT NULL,
    updatedAt INTEGER NOT NULL
);
CREATE TABLE Setting (
    key TEXT NOT NULL PRIMARY KEY,
    value TEXT NOT NULL,
    updatedAt INTEGER NOT NULL
);
CREATE TABLE Tag (
    id TEXT NOT NULL PRIMARY KEY,
    name TEXT NOT NULL UNIQUE COLLATE NOCASE,
    updatedAt INTEGER NOT NULL
);
CREATE TABLE RecipeTag (
    recipeId TEXT NOT NULL,
    tagId TEXT NOT NULL,
    updatedAt INTEGER NOT NULL,
    PRIMARY KEY (recipeId, tagId)
);
