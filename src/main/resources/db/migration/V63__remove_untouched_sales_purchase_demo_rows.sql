-- Remove only identifiable, untouched V2 demo rows and their V11/V14/V16 imports.
-- Keep edited rows and records referenced by later transactions. Do not change historical migrations.
DELETE b FROM bills b
JOIN business_records s ON s.organization_id=b.organization_id AND s.module='purchases'
  AND s.type='bills' AND s.record_number=b.bill_number AND s.notes='Seed bill'
WHERE b.organization_id=1 AND b.bill_number IN ('BILL-00045','BILL-00044')
  AND b.notes='Seed bill' AND b.updated_at=b.created_at
  AND NOT EXISTS (SELECT 1 FROM bill_payments d WHERE d.bill_id=b.id)
  AND NOT EXISTS (SELECT 1 FROM bill_activities d WHERE d.bill_id=b.id)
  AND NOT EXISTS (SELECT 1 FROM bill_items d WHERE d.bill_id=b.id AND (d.item_id<>0 OR d.item_name<>'Legacy bill amount'));

DELETE p FROM purchase_orders p
JOIN business_records s ON s.organization_id=p.organization_id AND s.module='purchases'
  AND s.type='orders' AND s.record_number=p.purchase_order_number AND s.notes='Seed purchase order'
WHERE p.organization_id=1 AND p.purchase_order_number IN ('PO-000128','PO-000127')
  AND p.notes='Seed purchase order' AND p.updated_at=p.created_at
  AND NOT EXISTS (SELECT 1 FROM bills d WHERE d.purchase_order_id=p.id)
  AND NOT EXISTS (SELECT 1 FROM purchase_order_items d WHERE d.purchase_order_id=p.id)
  AND NOT EXISTS (SELECT 1 FROM purchase_order_activities d WHERE d.purchase_order_id=p.id
    AND d.details<>'Imported from the existing Purchase Order records.');

DELETE v FROM vendors v
JOIN business_records s ON s.organization_id=v.organization_id AND s.module='purchases'
  AND s.type='vendors' AND s.record_number=v.vendor_number AND s.notes='Seed vendor'
WHERE v.organization_id=1 AND v.vendor_number IN ('VEN-0001','VEN-0002')
  AND v.updated_at=v.created_at AND v.vendor_name=s.party_name
  AND NOT EXISTS (SELECT 1 FROM bills d WHERE d.vendor_id=v.id)
  AND NOT EXISTS (SELECT 1 FROM purchase_orders d WHERE d.vendor_id=v.id)
  AND NOT EXISTS (SELECT 1 FROM expenses d WHERE d.vendor_id=v.id)
  AND NOT EXISTS (SELECT 1 FROM assets d WHERE d.vendor_id=v.id)
  AND NOT EXISTS (SELECT 1 FROM asset_disposals d WHERE d.buyer_vendor_id=v.id)
  AND NOT EXISTS (SELECT 1 FROM lead_activities d WHERE d.vendor_id=v.id)
  AND NOT EXISTS (SELECT 1 FROM vendor_bank_details d WHERE d.vendor_id=v.id);

DELETE s FROM business_records s
WHERE s.organization_id=1 AND s.updated_by IS NULL AND (
  (s.module='purchases' AND s.type='items' AND s.record_number IN ('ITEM-0001','ITEM-0002') AND s.notes='Seed item'
    AND NOT EXISTS (SELECT 1 FROM bill_items d WHERE d.item_id=s.id)
    AND NOT EXISTS (SELECT 1 FROM purchase_order_items d WHERE d.item_id=s.id))
  OR (s.module='purchases' AND s.type='vendors' AND s.record_number IN ('VEN-0001','VEN-0002') AND s.notes='Seed vendor'
    AND NOT EXISTS (SELECT 1 FROM vendors v WHERE v.organization_id=s.organization_id AND v.vendor_number=s.record_number))
  OR (s.module='purchases' AND s.type='bills' AND s.record_number IN ('BILL-00045','BILL-00044') AND s.notes='Seed bill'
    AND NOT EXISTS (SELECT 1 FROM bills b WHERE b.organization_id=s.organization_id AND b.bill_number=s.record_number))
  OR (s.module='purchases' AND s.type='orders' AND s.record_number IN ('PO-000128','PO-000127') AND s.notes='Seed purchase order'
    AND NOT EXISTS (SELECT 1 FROM purchase_orders p WHERE p.organization_id=s.organization_id AND p.purchase_order_number=s.record_number))
  OR (s.module='sales' AND s.type='invoices' AND s.record_number IN ('INV-000250','INV-000249') AND s.notes='Seed invoice'
  AND NOT EXISTS (SELECT 1 FROM invoice_payments d WHERE d.primary_invoice_id=s.id)
  AND NOT EXISTS (SELECT 1 FROM invoice_payment_allocations d WHERE d.invoice_id=s.id)
  AND NOT EXISTS (SELECT 1 FROM invoice_credit_allocations d WHERE d.invoice_id=s.id)
  AND NOT EXISTS (SELECT 1 FROM invoice_credit_note_links d WHERE d.invoice_id=s.id)
  AND NOT EXISTS (SELECT 1 FROM invoice_project_links d WHERE d.invoice_id=s.id)
  AND NOT EXISTS (SELECT 1 FROM fixed_cost_project_milestone d WHERE d.invoice_id=s.id)
  AND NOT EXISTS (SELECT 1 FROM e_invoice_details d WHERE d.invoice_id=s.id)
  AND NOT EXISTS (SELECT 1 FROM e_invoice_api_logs d WHERE d.invoice_id=s.id)
  AND NOT EXISTS (SELECT 1 FROM invoice_reminder_history d WHERE d.invoice_id=s.id)
  AND NOT EXISTS (SELECT 1 FROM invoice_communication_history d WHERE d.invoice_id=s.id)
  )
);
