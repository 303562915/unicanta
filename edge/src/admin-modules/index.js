// 后台全量管理模块注册表：把各域导出的 actions 合并成统一 Map。
import { actions as access } from "./access.js";
import { actions as airports } from "./airports.js";
import { actions as airportReviews } from "./airport-reviews.js";
import { actions as crowdAirports } from "./crowd-airports.js";
import { actions as audit } from "./audit.js";
import { actions as bugReports } from "./bug-reports.js";
import { actions as chat } from "./chat.js";
import { actions as commentReports } from "./comment-reports.js";
import { actions as config } from "./config.js";
import { actions as content } from "./content.js";
import { actions as dashboard } from "./dashboard.js";
import { actions as diagnostics } from "./diagnostics.js";
import { actions as fixes } from "./fixes.js";
import { actions as hyperos } from "./hyperos.js";
import { actions as points } from "./points.js";
import { actions as promotionAmbassadors } from "./promotion-ambassadors.js";
import { actions as recommend } from "./recommend.js";
import { actions as research } from "./research.js";
import { actions as sponsors } from "./sponsors.js";
import { actions as tools } from "./tools.js";
import { actions as users } from "./users.js";

export const adminModules = new Map();
for (const group of [
  access,
  airports,
  airportReviews,
  crowdAirports,
  audit,
  bugReports,
  chat,
  commentReports,
  config,
  content,
  dashboard,
  diagnostics,
  fixes,
  hyperos,
  points,
  promotionAmbassadors,
  recommend,
  research,
  sponsors,
  tools,
  users,
]) {
  for (const [name, handler] of Object.entries(group)) {
    if (typeof handler === "function") adminModules.set(name, handler);
  }
}
