package customer.inventory_app.handlers;

import com.sap.cds.services.handler.EventHandler;
import com.sap.cds.services.handler.annotations.On;
import com.sap.cds.services.handler.annotations.ServiceName;
import com.sap.cds.services.persistence.PersistenceService;
import com.sap.cds.ql.Select;
import com.sap.cds.ql.Update;
import com.sap.cds.ql.Insert;
import com.sap.cds.ql.cqn.CqnSelect;
import com.sap.cds.ql.cqn.CqnUpdate;
import com.sap.cds.ql.cqn.CqnInsert;
import com.sap.cds.Result;
import com.sap.cds.Row;

import org.springframework.stereotype.Component;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.web.client.RestTemplate;

import cds.gen.inventoryservice.FetchSupplierContext;
import cds.gen.inventoryservice.AddStockContext;
import cds.gen.inventoryservice.RemoveStockContext;
import cds.gen.inventory.Products;
import cds.gen.inventory.Products_;
import cds.gen.inventory.Suppliers;
import cds.gen.inventory.Suppliers_;
import cds.gen.inventory.StockMovements;
import cds.gen.inventory.StockMovements_;

import java.time.Instant;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

@Component
@ServiceName("InventoryService")
public class InventoryServiceHandler implements EventHandler {

    @Autowired
    private PersistenceService persistenceService;

    @On(event = "fetchSupplier")
    public void onFetchSupplier(FetchSupplierContext context) {
        System.out.println("===== FETCH SUPPLIER CALLED =====");
        String productID = context.getProductID();
        Integer supplierID = context.getSupplierID();

        // Validate product exists
        CqnSelect productSelect = Select.from(Products_.class).where(p -> p.ID().eq(productID));
        Result productResult = persistenceService.run(productSelect);
        
        if (productResult.rowCount() == 0) {
            context.setResult("Error: Product not found");
            context.setCompleted();
            return;
        }

        try {
            // Call external Northwind API
            String apiUrl = "https://services.odata.org/V2/Northwind/Northwind.svc/Suppliers(" 
                          + supplierID + ")?$format=json";
            
            System.out.println("Calling API: " + apiUrl);
            
            RestTemplate restTemplate = new RestTemplate();
            String jsonResponse = restTemplate.getForObject(apiUrl, String.class);
            
            System.out.println("API Response: " + jsonResponse);

            // Parse JSON response
            ObjectMapper mapper = new ObjectMapper();
            JsonNode root = mapper.readTree(jsonResponse);
            JsonNode supplierData = root.get("d");

            if (supplierData == null || !supplierData.has("CompanyName")) {
                context.setResult("Error: Invalid supplier data - CompanyName missing");
                context.setCompleted();
                return;
            }

            // Extract supplier data
            String companyName = supplierData.get("CompanyName").asText();
            String contactName = supplierData.has("ContactName") && !supplierData.get("ContactName").isNull() 
                ? supplierData.get("ContactName").asText() : "";
            String city = supplierData.has("City") && !supplierData.get("City").isNull()
                ? supplierData.get("City").asText() : "";
            String country = supplierData.has("Country") && !supplierData.get("Country").isNull()
                ? supplierData.get("Country").asText() : "";
            String phone = supplierData.has("Phone") && !supplierData.get("Phone").isNull()
                ? supplierData.get("Phone").asText() : "";

            System.out.println("Parsed Supplier Data:");
            System.out.println("  CompanyName: " + companyName);
            System.out.println("  ContactName: " + contactName);
            System.out.println("  City: " + city);
            System.out.println("  Country: " + country);
            System.out.println("  Phone: " + phone);

            // Check if supplier already exists
            CqnSelect supplierCheck = Select.from(Suppliers_.class)
                .where(s -> s.supplierID().eq(supplierID));
            Result existingSupplier = persistenceService.run(supplierCheck);

            String finalSupplierID;
            
            if (existingSupplier.rowCount() == 0) {
                // Create new supplier using Map (more reliable than entity setters)
                finalSupplierID = UUID.randomUUID().toString();
                
                Map<String, Object> supplierMap = new HashMap<>();
                supplierMap.put("ID", finalSupplierID);
                supplierMap.put("supplierID", supplierID);
                supplierMap.put("name", companyName);
                supplierMap.put("contactName", contactName);
                supplierMap.put("city", city);
                supplierMap.put("country", country);
                supplierMap.put("phone", phone);
                
                System.out.println("Inserting new supplier with data: " + supplierMap);
                
                CqnInsert insertSupplier = Insert.into(Suppliers_.class).entry(supplierMap);
                persistenceService.run(insertSupplier);
                
                System.out.println("Supplier inserted successfully");
            } else {
                // Use existing supplier
                Row existingRow = existingSupplier.single();
                finalSupplierID = existingRow.get("ID").toString();
                
                System.out.println("Supplier already exists with ID: " + finalSupplierID);
                
                // Update existing supplier with fresh data
                Map<String, Object> updateData = new HashMap<>();
                updateData.put("name", companyName);
                updateData.put("contactName", contactName);
                updateData.put("city", city);
                updateData.put("country", country);
                updateData.put("phone", phone);
                
                CqnUpdate updateSupplier = Update.entity(Suppliers_.class)
                    .where(s -> s.ID().eq(finalSupplierID))
                    .data(updateData);
                persistenceService.run(updateSupplier);
                
                System.out.println("Supplier updated with fresh data");
            }

            // Link supplier to product
            CqnUpdate updateProduct = Update.entity(Products_.class)
                .where(p -> p.ID().eq(productID))
                .data("supplier_ID", finalSupplierID);
            persistenceService.run(updateProduct);
            
            System.out.println("Product linked to supplier");

            context.setResult("Success: Supplier '" + companyName + 
                            "' fetched and linked to product");
            context.setCompleted();

        } catch (Exception e) {
            System.err.println("Error in fetchSupplier: " + e.getMessage());
            e.printStackTrace();
            context.setResult("Error: " + e.getMessage());
            context.setCompleted();
        }
    }

    @On(event = "addStock")
    public void onAddStock(AddStockContext context) {
        System.out.println("===== ADD STOCK CALLED =====");
        String productID = context.getProductID();
        Integer quantity = context.getQuantity();

        // Validate quantity
        if (quantity <= 0) {
            System.out.println("Error: Invalid quantity - must be positive");
            context.setResult(-1);
            context.setCompleted();
            return;
        }

        // Validate product exists
        CqnSelect productSelect = Select.from(Products_.class).where(p -> p.ID().eq(productID));
        Result productResult = persistenceService.run(productSelect);
        
        if (productResult.rowCount() == 0) {
            System.out.println("Error: Product not found");
            context.setResult(-1);
            context.setCompleted();
            return;
        }

        Row productRow = productResult.single();
        Integer currentStock = productRow.get("stock") != null ? 
                              ((Number) productRow.get("stock")).intValue() : 0;
        Integer newStock = currentStock + quantity;

        System.out.println("Current stock: " + currentStock + ", Adding: " + quantity + ", New stock: " + newStock);

        // Update stock
        CqnUpdate updateStock = Update.entity(Products_.class)
            .where(p -> p.ID().eq(productID))
            .data("stock", newStock);
        persistenceService.run(updateStock);

        // Record stock movement
        Map<String, Object> movementData = new HashMap<>();
        movementData.put("ID", UUID.randomUUID().toString());
        movementData.put("product_ID", productID);
        movementData.put("movementType", "IN");
        movementData.put("quantity", quantity);
        movementData.put("movementAt", Instant.now());

        CqnInsert insertMovement = Insert.into(StockMovements_.class).entry(movementData);
        persistenceService.run(insertMovement);

        System.out.println("Stock added successfully");
        
        context.setResult(newStock);
        context.setCompleted();
    }

    @On(event = "removeStock")
    public void onRemoveStock(RemoveStockContext context) {
        System.out.println("===== REMOVE STOCK CALLED =====");
        String productID = context.getProductID();
        Integer quantity = context.getQuantity();

        // Validate quantity
        if (quantity <= 0) {
            System.out.println("Error: Invalid quantity - must be positive");
            context.setResult(-1);
            context.setCompleted();
            return;
        }

        // Validate product exists
        CqnSelect productSelect = Select.from(Products_.class).where(p -> p.ID().eq(productID));
        Result productResult = persistenceService.run(productSelect);
        
        if (productResult.rowCount() == 0) {
            System.out.println("Error: Product not found");
            context.setResult(-1);
            context.setCompleted();
            return;
        }

        Row productRow = productResult.single();
        Integer currentStock = productRow.get("stock") != null ? 
                              ((Number) productRow.get("stock")).intValue() : 0;

        // Validate sufficient stock
        if (currentStock < quantity) {
            System.out.println("Error: Insufficient stock. Current: " + currentStock + ", Requested: " + quantity);
            context.setResult(-1);
            context.setCompleted();
            return;
        }

        Integer newStock = currentStock - quantity;
        
        System.out.println("Current stock: " + currentStock + ", Removing: " + quantity + ", New stock: " + newStock);

        // Update stock
        CqnUpdate updateStock = Update.entity(Products_.class)
            .where(p -> p.ID().eq(productID))
            .data("stock", newStock);
        persistenceService.run(updateStock);

        // Record stock movement
        Map<String, Object> movementData = new HashMap<>();
        movementData.put("ID", UUID.randomUUID().toString());
        movementData.put("product_ID", productID);
        movementData.put("movementType", "OUT");
        movementData.put("quantity", quantity);
        movementData.put("movementAt", Instant.now());

        CqnInsert insertMovement = Insert.into(StockMovements_.class).entry(movementData);
        persistenceService.run(insertMovement);

        System.out.println("Stock removed successfully");
        
        context.setResult(newStock);
        context.setCompleted();
    }
}