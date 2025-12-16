namespace inventory;

entity Products {
    key ID       : UUID;
    name         : String(100);
    category     : String(50);
    price        : Decimal(10,2);
    stock        : Integer default 0;
    supplier     : Association to Suppliers;
}

entity Suppliers {
    key ID          : UUID;
    supplierID      : Integer;  // External API ID
    name            : String(100);
    contactName     : String(100);
    city            : String(50);
    country         : String(50);
    phone           : String(30);
}

entity StockMovements {
    key ID           : UUID;
    product          : Association to Products;
    movementType     : String(10); // IN or OUT
    quantity         : Integer;
    movementAt       : Timestamp;
}