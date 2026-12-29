# FunShop

A configurable inventory-based shop plugin for the FunSMP Paper server. Categories, products, prices, GUI layout and messages are managed in YAML files.

## Requirements

- Paper 26.4.1
- Java 25
- Vault and a Vault-compatible economy provider (FunEconomy recommended)

## Features

- Configurable category and item catalogs
- Buy and sell flows with preset or custom quantities
- Vault economy integration, balance and inventory checks
- Paginated category menus and MiniMessage text
- Geyser/Floodgate-friendly standard inventory menus
- Reloadable configuration and administrative open command

## Installation

1. Install Vault and FunEconomy.
2. Copy `target/FunShop.jar` into the server's `plugins` directory.
3. Start the server once, then edit `plugins/FunShop/config.yml` and `messages.yml`.
4. Restart the server or run `/shop reload`.

Vault is a soft dependency at plugin load time, but the shop requires a working Vault economy provider to transact.

## Commands

| Command | Description |
| --- | --- |
| `/shop` | Open the shop |
| `/shop reload` | Reload configuration |
| `/shop open <player>` | Open the shop for another player |

## Permissions

- `funshop.use` — use the shop
- `funshop.admin` — grants both admin permissions
- `funshop.admin.reload` — reload configuration
- `funshop.admin.open` — open a shop for another player

## Vault

FunShop does not implement its own currency. All balances and transactions go through the Vault Economy provider. Ensure FunEconomy exposes a Vault provider.

## Categories and configuration

Edit `categories` in `config.yml` to add, remove or change categories and products. Each product supports material, name, lore, buy/sell prices and independent buy/sell enable flags. Use valid Bukkit `Material` names. The dragon egg is disabled by default.

## Build

Run `mvn -B clean verify` with JDK 25. The resulting plugin is `target/FunShop.jar`. GitHub Actions builds and uploads the JAR as the `FunShop` artifact.
