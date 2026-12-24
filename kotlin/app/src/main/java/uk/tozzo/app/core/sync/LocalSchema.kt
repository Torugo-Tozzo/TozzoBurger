package uk.tozzo.app.core.sync

import com.powersync.db.schema.Column
import com.powersync.db.schema.Schema
import com.powersync.db.schema.Table
import com.powersync.db.schema.TrackPreviousValuesOptions

/** Local-only table with the ops the server rejected: their data is gone once the batch completes. */
const val SYNC_REJECTIONS_TABLE = "sync_rejections"

/** The local database: the tables synced from the API, plus [SYNC_REJECTIONS_TABLE]. */
val localSchema: Schema =
    Schema(
        listOf(
            Table(
                "product_types",
                listOf(
                    Column.text("description"),
                    Column.text("color"),
                    Column.integer("is_active"),
                    Column.text("deleted_at"),
                ),
            ),
            Table(
                "products",
                listOf(
                    Column.text("name"),
                    Column.text("price"),
                    Column.text("ingredients"),
                    Column.text("product_type_id"),
                    Column.text("image_key"),
                    Column.text("deleted_at"),
                ),
            ),
            // driver_* come from the server; items_json, close_json and delivery_json never do: they hold
            // what the device changed (the full item list, the closing, a delivery action), which the
            // upload turns into the orders PUT/PATCH.
            // customer_name is tracked as a previous value: a DELETE carries no data, and the rejection of an order
            // delete must still name the customer of the row that is already gone.
            Table(
                "orders",
                listOf(
                    Column.text("customer_name"),
                    Column.integer("is_open"),
                    Column.integer("is_delivery"),
                    Column.text("delivery_address"),
                    Column.text("delivery_address_details"),
                    Column.text("delivery_started_at"),
                    Column.text("opened_at"),
                    Column.text("updated_at"),
                    Column.text("deleted_at"),
                    Column.text("total"),
                    Column.text("seller_id"),
                    Column.text("driver_id"),
                    Column.text("external_driver_name"),
                    Column.text("external_driver_phone"),
                    Column.text("items_json"),
                    Column.text("close_json"),
                    Column.text("delivery_json"),
                ),
                trackPreviousValues = TrackPreviousValuesOptions(columnFilter = listOf("customer_name")),
            ),
            Table(
                "order_items",
                listOf(
                    Column.text("order_id"),
                    Column.text("product_id"),
                    Column.integer("quantity"),
                    Column.text("status"),
                    Column.text("unit_price"),
                    Column.text("kitchen_ready_at"),
                    Column.text("deleted_at"),
                ),
            ),
            // items_json never comes from the server: it holds the lines of a sale made on the device,
            // which the upload embeds in the sales PUT (the server creates the items).
            Table(
                "sales",
                listOf(
                    Column.text("total"),
                    Column.text("sold_at"),
                    Column.text("customer_name"),
                    Column.integer("is_cancelled"),
                    Column.text("payment_method"),
                    Column.text("seller_id"),
                    Column.text("order_id"),
                    Column.text("service_order_id"),
                    Column.text("items_json"),
                ),
            ),
            Table(
                "sale_items",
                listOf(
                    Column.text("sale_id"),
                    Column.text("product_id"),
                    Column.integer("quantity"),
                    Column.text("unit_price"),
                    Column.text("deleted_at"),
                ),
            ),
            Table(
                "services",
                listOf(Column.text("name"), Column.text("description"), Column.text("reference_price")),
                // So the rejection of a delete can still name the service.
                trackPreviousValues = TrackPreviousValuesOptions(columnFilter = listOf("name")),
            ),
            Table(
                "sale_service_items",
                listOf(
                    Column.text("sale_id"),
                    Column.text("description"),
                    Column.text("details"),
                    Column.integer("quantity"),
                    Column.text("unit_price"),
                ),
            ),
            // accepted_quote and pending_items are the JSON of the server.
            Table(
                "service_orders",
                listOf(
                    Column.text("customer_name"),
                    Column.text("description"),
                    Column.text("status"),
                    Column.text("due_at"),
                    Column.text("completed_at"),
                    Column.text("created_at"),
                    Column.text("updated_at"),
                    Column.text("responsible_id"),
                    Column.text("accepted_quote"),
                    Column.text("pending_items"),
                ),
            ),
            Table(
                "service_order_items",
                listOf(
                    Column.text("service_order_id"),
                    Column.text("product_id"),
                    Column.text("service_id"),
                    Column.text("kind"),
                    Column.text("description"),
                    Column.text("details"),
                    Column.integer("quantity"),
                    Column.text("unit_price"),
                    Column.integer("is_supplement"),
                    Column.text("created_at"),
                ),
            ),
            Table(
                "service_order_events",
                listOf(
                    Column.text("service_order_id"),
                    Column.text("to_status"),
                    Column.text("action"),
                    Column.text("user_id"),
                    Column.text("created_at"),
                ),
            ),
            // Never downloaded: each row is one action on a service order, the only thing of the module that
            // is uploaded (see ServiceOrders).
            Table(
                "service_order_commands",
                listOf(
                    Column.text("order_id"),
                    Column.text("action"),
                    Column.text("customer_name"),
                    Column.text("description"),
                    Column.text("due_at"),
                    Column.text("responsible_id"),
                    Column.text("items_json"),
                ),
                insertOnly = true,
            ),
            Table(
                "calendar_events",
                listOf(
                    Column.text("type"),
                    Column.text("title"),
                    Column.text("employee_id"),
                    Column.text("start_date"),
                    Column.text("start_time"),
                    Column.text("end_date"),
                    Column.text("end_time"),
                    Column.integer("repeat_weekly"),
                    Column.text("repeat_until"),
                ),
            ),
            Table(
                "calendar_shifts",
                listOf(
                    Column.text("title"),
                    Column.text("start_date"),
                    Column.text("start_time"),
                    Column.text("end_date"),
                    Column.text("end_time"),
                    Column.integer("repeat_weekly"),
                    Column.text("repeat_until"),
                ),
            ),
            Table(
                "calendar_shift_assignments",
                listOf(
                    Column.text("shift_id"),
                    Column.text("employee_id"),
                    Column.text("start_date"),
                    Column.text("start_time"),
                    Column.text("end_date"),
                    Column.text("end_time"),
                ),
            ),
            // Only the business hours of the own establishment.
            Table("establishment", listOf(Column.text("business_hours"))),
            // Never downloaded, like service_order_commands (see StaffCalendar).
            Table(
                "calendar_commands",
                listOf(
                    Column.text("entry_id"),
                    Column.text("action"),
                    Column.text("payload_json"),
                ),
                insertOnly = true,
            ),
            Table.localOnly("api_cache", listOf(Column.text("body"))),
            Table("print_logs", listOf(Column.text("device_id"), Column.text("printed_at"))),
            Table("users", listOf(Column.text("name"), Column.text("role"))),
            Table.localOnly(
                SYNC_REJECTIONS_TABLE,
                listOf(
                    Column.text("op_id"),
                    Column.text("table_name"),
                    Column.text("row_id"),
                    Column.text("op"),
                    Column.text("code"),
                    Column.text("detail"),
                    // The op's data as JSON (without items_json) and a short text for the screen.
                    Column.text("op_data"),
                    Column.text("summary"),
                    Column.text("created_at"),
                ),
            ),
        ),
    )
