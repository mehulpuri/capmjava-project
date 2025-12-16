using inventory as db from '../db/schema';

service InventoryService {
    entity Products as projection on db.Products;
    entity Suppliers as projection on db.Suppliers;
    entity StockMovements as projection on db.StockMovements;

    action addStock(productID : UUID, quantity : Integer) returns Integer;
    action removeStock(productID : UUID, quantity : Integer) returns Integer;
    action fetchSupplier(productID : UUID, supplierID : Integer) returns String;
}