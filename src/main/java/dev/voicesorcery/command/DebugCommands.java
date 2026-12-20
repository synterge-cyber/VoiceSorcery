package dev.voicesorcery.command;

import java.util.List;
import java.util.UUID;

import com.mojang.brigadier.arguments.BoolArgumentType;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;

import dev.voicesorcery.VoiceSorcery;
import dev.voicesorcery.balance.BalanceDefaults;
import dev.voicesorcery.balance.CostModel;
import dev.voicesorcery.balance.WandTier;
import dev.voicesorcery.blueprint.Blueprint;
import dev.voicesorcery.command.vfx.VfxDebugCommand;
import dev.voicesorcery.blueprint.BlueprintCodec;
import dev.voicesorcery.blueprint.BlueprintValidator;
import dev.voicesorcery.config.ServerConfig;
import dev.voicesorcery.debug.Phase3SelfTest;
import dev.voicesorcery.debug.ProgramFixtures;
import dev.voicesorcery.program.SpellProgramInspector;
import dev.voicesorcery.program.compile.CompileContext;
import dev.voicesorcery.program.compile.CompiledSpell;
import dev.voicesorcery.program.compile.SpellCompiler;
import dev.voicesorcery.spell.runtime.CastInstanceService;
import dev.voicesorcery.progression.CodexEntry;
import dev.voicesorcery.progression.GrimoirePage;
import dev.voicesorcery.progression.MutationService;
import dev.voicesorcery.progression.PlayerProgress;
import dev.voicesorcery.progression.ProgressionService;
import dev.voicesorcery.progression.TrialDefinition;
import dev.voicesorcery.progression.TrialService;
import dev.voicesorcery.registry.ModItems;
import dev.voicesorcery.research.ResearchService;
import dev.voicesorcery.spell.CastService;
import dev.voicesorcery.spell.CastSession;
import dev.voicesorcery.word.WordRegistry;

import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.permissions.Permissions;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

/** Operator-only debug commands: Phase 3 cast sandbox + Phase 4 progression loop. */
public final class DebugCommands {
	private DebugCommands() {
	}

	public static void register() {
		CommandRegistrationCallback.EVENT.register((dispatcher, registryAccess, environment) -> {
			dispatcher.register(Commands.literal("voicesorcery")
					.requires(source -> source.permissions().hasPermission(Permissions.COMMANDS_GAMEMASTER))
					.then(Commands.literal("reload").executes(context -> {
						VoiceSorcery.reloadServerConfig();
						context.getSource().sendSuccess(() -> Component.literal(
								"VoiceSorcery config reloaded (pvp=" + VoiceSorcery.serverConfig().pvp.enabled
										+ ", pvpDamageScale=" + VoiceSorcery.serverConfig().pvp.damageScale
										+ ", pvpControlScale=" + VoiceSorcery.serverConfig().pvp.controlScale + ")"
						), true);
						return 1;
					}))
					.then(VfxDebugCommand.command())
					.then(Commands.literal("debug")
							.requires(source -> source.permissions().hasPermission(Permissions.COMMANDS_GAMEMASTER)
									&& VoiceSorcery.serverConfig().debugCommandsEnabled)
							.executes(context -> state(context.getSource()))
							.then(Commands.literal("firstattune").executes(context -> {
								if (!debugEnabled(context.getSource())) {
									return 0;
								}
								ServerPlayer player = context.getSource().getPlayerOrException();
								return report(context.getSource(), ProgressionService.firstAttune(player), "first_attune");
							}))
							.then(Commands.literal("kit").executes(context -> {
								if (!debugEnabled(context.getSource())) {
									return 0;
								}
								ServerPlayer player = context.getSource().getPlayerOrException();
								kit(player);
								context.getSource().sendSuccess(() -> Component.literal("Gave Phase 4 debug kit"), false);
								return 1;
							}))
							.then(Commands.literal("research")
									.then(Commands.argument("word", StringArgumentType.word()).executes(context -> {
										if (!debugEnabled(context.getSource())) {
											return 0;
										}
										ServerPlayer player = context.getSource().getPlayerOrException();
										Identifier wordId = parseId(StringArgumentType.getString(context, "word"));
										return report(context.getSource(), ResearchService.research(player, wordId), "research");
									})))
							.then(Commands.literal("forge")
									.then(Commands.argument("form", StringArgumentType.word())
											.then(Commands.argument("effect", StringArgumentType.word())
													.then(Commands.argument("range", IntegerArgumentType.integer(0, 2))
															.then(Commands.argument("size", IntegerArgumentType.integer(0, 2))
																	.then(Commands.argument("split", BoolArgumentType.bool())
																			.then(Commands.argument("name", StringArgumentType.greedyString())
																					.executes(context -> {
																						if (!debugEnabled(context.getSource())) {
																							return 0;
																						}
																						ServerPlayer player = context.getSource().getPlayerOrException();
																						Identifier form = parseId(StringArgumentType.getString(context, "form"));
																						Identifier effect = parseId(StringArgumentType.getString(context, "effect"));
																						int range = IntegerArgumentType.getInteger(context, "range");
																						int size = IntegerArgumentType.getInteger(context, "size");
																						boolean split = BoolArgumentType.getBool(context, "split");
																						List<Identifier> modifiers = split ? List.of(WordRegistry.SPLIT) : List.of();
																						Blueprint blueprint = Blueprint.forged(form, effect, modifiers, range, size);
																						String name = StringArgumentType.getString(context, "name");
																						return report(context.getSource(),
																								ProgressionService.forge(player, blueprint, name), "forge");
																					}))))))))
							.then(Commands.literal("reinscribe")
									.then(Commands.argument("signature", StringArgumentType.word())
											.then(Commands.argument("name", StringArgumentType.greedyString()).executes(context -> {
												if (!debugEnabled(context.getSource())) {
													return 0;
												}
												ServerPlayer player = context.getSource().getPlayerOrException();
												String signature = StringArgumentType.getString(context, "signature");
												String name = StringArgumentType.getString(context, "name");
												return report(context.getSource(),
														ProgressionService.reinscribe(player, signature, name), "reinscribe");
											}))))
							.then(Commands.literal("delete")
									.then(Commands.argument("pageId", StringArgumentType.word()).executes(context -> {
										if (!debugEnabled(context.getSource())) {
											return 0;
										}
										ServerPlayer player = context.getSource().getPlayerOrException();
										UUID pageId = parseUuid(context, "pageId");
										if (pageId == null) {
											return 0;
										}
										return report(context.getSource(), ProgressionService.deletePage(player, pageId), "delete");
									})))
							.then(Commands.literal("forget")
									.then(Commands.argument("signature", StringArgumentType.word())
											.executes(context -> {
												if (!debugEnabled(context.getSource())) {
													return 0;
												}
												ServerPlayer player = context.getSource().getPlayerOrException();
												String signature = StringArgumentType.getString(context, "signature");
												return report(context.getSource(),
														ProgressionService.forgetCodexEntry(player, signature, false), "forget");
											})
											.then(Commands.literal("confirm").executes(context -> {
												if (!debugEnabled(context.getSource())) {
													return 0;
												}
												ServerPlayer player = context.getSource().getPlayerOrException();
												String signature = StringArgumentType.getString(context, "signature");
												return report(context.getSource(),
														ProgressionService.forgetCodexEntry(player, signature, true), "forget");
											}))))
							.then(Commands.literal("trial")
									.then(Commands.argument("pageId", StringArgumentType.word())
											.then(Commands.argument("event", StringArgumentType.word()).executes(context -> {
												if (!debugEnabled(context.getSource())) {
													return 0;
												}
												ServerPlayer player = context.getSource().getPlayerOrException();
												UUID pageId = parseUuid(context, "pageId");
												if (pageId == null) {
													return 0;
												}
												TrialDefinition event = TrialDefinition.byId(
														parseId(StringArgumentType.getString(context, "event")));
												if (event == null) {
													context.getSource().sendFailure(Component.literal("Unknown trial event"));
													return 0;
												}
												boolean recorded = TrialService.recordEvent(player, pageId, event);
												context.getSource().sendSuccess(() -> Component.literal(
														"Trial " + event.id() + " recorded=" + recorded), false);
												return recorded ? 1 : 0;
											}))))
							.then(Commands.literal("mutations")
									.then(Commands.argument("pageId", StringArgumentType.word()).executes(context -> {
										if (!debugEnabled(context.getSource())) {
											return 0;
										}
										ServerPlayer player = context.getSource().getPlayerOrException();
										UUID pageId = parseUuid(context, "pageId");
										if (pageId == null) {
											return 0;
										}
										GrimoirePage page = ProgressionService.progress(player).page(pageId);
										if (page == null) {
											context.getSource().sendFailure(Component.literal("No such page: " + pageId));
											return 0;
										}
										StringBuilder builder = new StringBuilder("Mutations:");
										for (MutationService.Option option : MutationService.options(player, page)) {
											builder.append(' ').append(option.definition().id())
													.append("(weight=").append(option.weight())
													.append(",fits=").append(option.fitsCurrentWand())
													.append(",adeptFits=").append(option.fitsAdeptWand()).append(')');
										}
										context.getSource().sendSuccess(() -> Component.literal(builder.toString()), false);
										return 1;
									})))
							.then(Commands.literal("mutate")
									.then(Commands.argument("pageId", StringArgumentType.word())
											.then(Commands.argument("mutation", StringArgumentType.word()).executes(context -> {
												if (!debugEnabled(context.getSource())) {
													return 0;
												}
												ServerPlayer player = context.getSource().getPlayerOrException();
												UUID pageId = parseUuid(context, "pageId");
												if (pageId == null) {
													return 0;
												}
												Identifier mutation = parseId(StringArgumentType.getString(context, "mutation"));
												MutationService.Result result = MutationService.choose(player, pageId, mutation);
												String text = "mutate success=" + result.success()
														+ " reason=" + result.reason()
														+ " adeptRequired=" + result.adeptRequired()
														+ (result.page() == null ? "" : " effective="
														+ BlueprintCodec.encode(result.page().effectiveBlueprint())
														+ " signature=" + result.page().signature());
												if (result.success()) {
													context.getSource().sendSuccess(() -> Component.literal(text), false);
													return 1;
												}
												context.getSource().sendFailure(Component.literal(text));
												return 0;
											}))))
							.then(Commands.literal("upgrade").executes(context -> {
								if (!debugEnabled(context.getSource())) {
									return 0;
								}
								ServerPlayer player = context.getSource().getPlayerOrException();
								return report(context.getSource(), ProgressionService.upgradeToAdept(player), "upgrade");
							}))
							.then(Commands.literal("rename")
									.then(Commands.argument("pageId", StringArgumentType.word())
											.then(Commands.argument("name", StringArgumentType.greedyString()).executes(context -> {
												if (!debugEnabled(context.getSource())) {
													return 0;
												}
												ServerPlayer player = context.getSource().getPlayerOrException();
												UUID pageId = parseUuid(context, "pageId");
												if (pageId == null) {
													return 0;
												}
												return report(context.getSource(), ProgressionService.renamePage(
														player, pageId, StringArgumentType.getString(context, "name")), "rename");
											}))))
							.then(Commands.literal("sync").executes(context -> {
								if (!debugEnabled(context.getSource())) {
									return 0;
								}
								ServerPlayer player = context.getSource().getPlayerOrException();
								ProgressionService.sync(player);
								context.getSource().sendSuccess(() -> Component.literal("Synced progression"), false);
								return 1;
							}))
							.then(Commands.literal("give")
									.then(Commands.argument("tier", StringArgumentType.word()).executes(context -> {
										if (!debugEnabled(context.getSource())) {
											return 0;
										}
										ServerPlayer player = context.getSource().getPlayerOrException();
										String tierValue = StringArgumentType.getString(context, "tier").toLowerCase();
										WandTier tier;
										if (tierValue.equals("adept")) {
											tier = WandTier.ADEPT;
										} else if (tierValue.equals("masters")) {
											tier = WandTier.MASTERS;
										} else if (tierValue.equals("apprentice")) {
											tier = WandTier.APPRENTICE;
										} else {
											context.getSource().sendFailure(Component.literal("Unknown wand tier: " + tierValue));
											return 0;
										}
										player.setItemSlot(EquipmentSlot.MAINHAND, ModItems.wandFor(tier));
										context.getSource().sendSuccess(() -> Component.literal("Gave " + tier.id() + " wand"), false);
										return 1;
									})))
							.then(Commands.literal("aether")
									.then(Commands.argument("value", IntegerArgumentType.integer(0, 100000)).executes(context -> {
										if (!debugEnabled(context.getSource())) {
											return 0;
										}
										ServerPlayer player = context.getSource().getPlayerOrException();
										int value = IntegerArgumentType.getInteger(context, "value");
										ProgressionService.progress(player).setAether(value);
										ProgressionService.sync(player);
										context.getSource().sendSuccess(() -> Component.literal("Aether set to " + value), false);
										return 1;
									})))
							.then(Commands.literal("page")
									.then(Commands.argument("form", StringArgumentType.word())
											.then(Commands.argument("effect", StringArgumentType.word())
													.then(Commands.argument("range", IntegerArgumentType.integer(0, 2))
															.then(Commands.argument("size", IntegerArgumentType.integer(0, 2))
																	.then(Commands.argument("split", BoolArgumentType.bool()).executes(context -> {
																		if (!debugEnabled(context.getSource())) {
																			return 0;
																		}
																		ServerPlayer player = context.getSource().getPlayerOrException();
																		Identifier form = parseId(StringArgumentType.getString(context, "form"));
																		Identifier effect = parseId(StringArgumentType.getString(context, "effect"));
																		int range = IntegerArgumentType.getInteger(context, "range");
																		int size = IntegerArgumentType.getInteger(context, "size");
																		boolean split = BoolArgumentType.getBool(context, "split");
																		List<Identifier> modifiers = split ? List.of(WordRegistry.SPLIT) : List.of();
																		Blueprint blueprint = Blueprint.forged(form, effect, modifiers, range, size);
																		return createPage(context.getSource(), player, blueprint, false);
																	})))))))
							.then(Commands.literal("cantrip").executes(context -> {
								if (!debugEnabled(context.getSource())) {
									return 0;
								}
								ServerPlayer player = context.getSource().getPlayerOrException();
								return createPage(context.getSource(), player, Blueprint.cantrip(), true);
							}))
							.then(Commands.literal("attune")
									.then(Commands.argument("pageId", StringArgumentType.word())
											.then(Commands.argument("attuned", BoolArgumentType.bool()).executes(context -> {
												if (!debugEnabled(context.getSource())) {
													return 0;
												}
												ServerPlayer player = context.getSource().getPlayerOrException();
												UUID pageId = parseUuid(context, "pageId");
												if (pageId == null) {
													return 0;
												}
												boolean attuned = BoolArgumentType.getBool(context, "attuned");
												return report(context.getSource(),
														ProgressionService.attunePage(player, pageId, attuned), "attune");
											}))))
							.then(Commands.literal("cast")
									.then(Commands.argument("pageId", StringArgumentType.word()).executes(context -> {
										if (!debugEnabled(context.getSource())) {
											return 0;
										}
										ServerPlayer player = context.getSource().getPlayerOrException();
										UUID pageId = parseUuid(context, "pageId");
										if (pageId == null) {
											return 0;
										}
										CastService.BeginResult result = VoiceSorcery.castService().begin(player, pageId);
										if (!result.accepted()) {
											context.getSource().sendFailure(Component.literal("Cast rejected: " + result.reason()));
											return 0;
										}
										context.getSource().sendSuccess(() -> Component.literal(
												"Cast started session=" + result.session().sessionId()
														+ " page=" + pageId
														+ " endTick=" + result.session().endGameTick()), false);
										return 1;
									})))
							.then(Commands.literal("cancel").executes(context -> {
								if (!debugEnabled(context.getSource())) {
									return 0;
								}
								ServerPlayer player = context.getSource().getPlayerOrException();
								boolean cancelled = VoiceSorcery.castService().cancel(player);
								context.getSource().sendSuccess(() -> Component.literal("Cancelled=" + cancelled), false);
								return cancelled ? 1 : 0;
							}))
							.then(Commands.literal("clear").executes(context -> {
								if (!debugEnabled(context.getSource())) {
									return 0;
								}
								ServerPlayer player = context.getSource().getPlayerOrException();
								ProgressionService.resetPlayer(player);
								context.getSource().sendSuccess(() -> Component.literal(
										"Reset progression and casting data for " + player.getUUID()), false);
								return 1;
							}))
							.then(Commands.literal("state").executes(context -> state(context.getSource())))
							.then(Commands.literal("pages").executes(context -> pages(context.getSource())))
							.then(Commands.literal("codex").executes(context -> codex(context.getSource())))
							.then(Commands.literal("selftest")
									.executes(context -> Phase3SelfTest.start(context.getSource()))
									.then(Commands.literal("status").executes(context -> Phase3SelfTest.status(context.getSource()))))
							.then(Commands.literal("phase4selftest")
									.executes(context -> dev.voicesorcery.debug.Phase4SelfTest.start(context.getSource()))
									.then(Commands.literal("status").executes(context ->
											dev.voicesorcery.debug.Phase4SelfTest.status(context.getSource()))))
							.then(Commands.literal("phase5selftest")
									.executes(context -> dev.voicesorcery.debug.Phase5SelfTest.start(context.getSource()))
									.then(Commands.literal("status").executes(context ->
											dev.voicesorcery.debug.Phase5SelfTest.status(context.getSource()))))
							.then(Commands.literal("phase6selftest")
									.executes(context -> dev.voicesorcery.debug.Phase6SelfTest.start(context.getSource()))
									.then(Commands.literal("status").executes(context ->
											dev.voicesorcery.debug.Phase6SelfTest.status(context.getSource()))))
							.then(Commands.literal("phase8selftest")
									.executes(context -> dev.voicesorcery.debug.Phase8SelfTest.start(context.getSource()))
									.then(Commands.literal("status").executes(context ->
											dev.voicesorcery.debug.Phase8SelfTest.status(context.getSource()))))
							.then(Commands.literal("phase9selftest")
									.executes(context -> dev.voicesorcery.debug.Phase9SelfTest.start(context.getSource()))
									.then(Commands.literal("status").executes(context ->
											dev.voicesorcery.debug.Phase9SelfTest.status(context.getSource()))))
							.then(Commands.literal("phase10selftest")
									.executes(context -> dev.voicesorcery.debug.Phase10SelfTest.start(context.getSource()))
									.then(Commands.literal("status").executes(context ->
											dev.voicesorcery.debug.Phase10SelfTest.status(context.getSource()))))
							.then(Commands.literal("phase11selftest")
									.executes(context -> dev.voicesorcery.debug.Phase11SelfTest.start(context.getSource()))
									.then(Commands.literal("status").executes(context ->
											dev.voicesorcery.debug.Phase11SelfTest.status(context.getSource()))))
							.then(programCommand())
							.then(stressCommand())));
		});
	}

	private static com.mojang.brigadier.builder.LiteralArgumentBuilder<CommandSourceStack> programCommand() {
		return Commands.literal("program")
				.then(Commands.literal("list").executes(context -> {
					if (!debugEnabled(context.getSource())) {
						return 0;
					}
					StringBuilder builder = new StringBuilder("Program fixtures:");
					for (String name : ProgramFixtures.allNames()) {
						builder.append(' ').append(name);
					}
					String text = builder.toString();
					context.getSource().sendSuccess(() -> Component.literal(text), false);
					return 1;
				}))
				.then(Commands.literal("templates").executes(context -> {
					if (!debugEnabled(context.getSource())) {
						return 0;
					}
					StringBuilder builder = new StringBuilder("Spellcraft templates:");
					for (dev.voicesorcery.program.SpellcraftTemplates.Template template
							: dev.voicesorcery.program.SpellcraftTemplates.all()) {
						builder.append(' ').append(template.id());
					}
					String text = builder.toString();
					context.getSource().sendSuccess(() -> Component.literal(text), false);
					return 1;
				}))
				.then(Commands.literal("template")
						.then(Commands.argument("id", StringArgumentType.word()).executes(context -> {
							if (!debugEnabled(context.getSource())) {
								return 0;
							}
							String id = StringArgumentType.getString(context, "id");
							dev.voicesorcery.program.SpellcraftTemplates.Template template =
									dev.voicesorcery.program.SpellcraftTemplates.find(id);
							if (template == null) {
								context.getSource().sendFailure(Component.literal("Unknown template: " + id));
								return 0;
							}
							ServerConfig config = VoiceSorcery.serverConfig();
							var program = template.build();
							var validation = dev.voicesorcery.program.validate.ProgramValidator.validate(program,
									new dev.voicesorcery.program.validate.ProgramValidator.ValidationContext(config)
											.withBudget(dev.voicesorcery.progression.ProficiencyService.profile(
													WandTier.MASTERS,
													config.balance.researchComplexityBonusMax,
													config.balance.completedPagePowerBonusMax, config),
													WordRegistry.allIds()));
							var plan = dev.voicesorcery.program.compile.ProgramCostRules.plan(program.nodes(),
									config.toBalanceDefaults(), config);
							String required = dev.voicesorcery.progression.ProgressionService.requiredTier(
									program, plan, config);
							String share = dev.voicesorcery.progression.ProgressionService.safeShareCode(program);
							String text = "template " + template.id() + " valid=" + validation.valid()
									+ " requiredTier=" + required + " shareCode=" + share.length() + " chars";
							if (validation.valid()) {
								context.getSource().sendSuccess(() -> Component.literal(text), false);
								return 1;
							}
							context.getSource().sendFailure(Component.literal(text + " errors=" + validation.errors()));
							return 0;
						})))
				.then(Commands.literal("inspect")
						.then(Commands.argument("fixture", StringArgumentType.word()).executes(context -> {
							if (!debugEnabled(context.getSource())) {
								return 0;
							}
							String name = StringArgumentType.getString(context, "fixture");
							ProgramFixtures.Fixture fixture = ProgramFixtures.find(name).orElse(null);
							if (fixture == null) {
								context.getSource().sendFailure(Component.literal("Unknown program fixture: " + name));
								return 0;
							}
							SpellProgramInspector.Inspection inspection = SpellProgramInspector.inspect(
									fixture.document(), CompileContext.of(VoiceSorcery.serverConfig()), WandTier.APPRENTICE);
							String rendered = inspection.render();
							for (String line : rendered.split("\n")) {
								context.getSource().sendSuccess(() -> Component.literal(line), false);
							}
							return inspection.valid() ? 1 : 0;
						})))
				.then(Commands.literal("validate")
						.executes(context -> {
							if (!debugEnabled(context.getSource())) {
								return 0;
							}
							boolean allValid = true;
							for (ProgramFixtures.Fixture fixture : ProgramFixtures.all()) {
								SpellProgramInspector.Inspection inspection = SpellProgramInspector.inspect(
										fixture.document(), CompileContext.of(VoiceSorcery.serverConfig()),
										WandTier.APPRENTICE);
								String text = "validate " + fixture.name() + " valid=" + inspection.valid()
										+ (inspection.valid() ? "" : " errors=" + inspection.errors());
								context.getSource().sendSuccess(() -> Component.literal(text), false);
								allValid &= inspection.valid();
							}
							for (ProgramFixtures.Fixture fixture : ProgramFixtures.allInvalid()) {
								SpellProgramInspector.Inspection inspection = SpellProgramInspector.inspect(
										fixture.document(), CompileContext.of(VoiceSorcery.serverConfig()),
										WandTier.APPRENTICE);
								String text = "validate " + fixture.name() + " valid=" + inspection.valid()
										+ " errors=" + inspection.errors().stream()
										.map(error -> error.code().code()).toList();
								context.getSource().sendSuccess(() -> Component.literal(text), false);
								allValid &= !inspection.valid();
							}
							return allValid ? 1 : 0;
						})
						.then(Commands.argument("fixture", StringArgumentType.word()).executes(context -> {
							if (!debugEnabled(context.getSource())) {
								return 0;
							}
							String name = StringArgumentType.getString(context, "fixture");
							ProgramFixtures.Fixture fixture = ProgramFixtures.find(name).orElse(null);
							if (fixture == null) {
								context.getSource().sendFailure(Component.literal("Unknown program fixture: " + name));
								return 0;
							}
							SpellProgramInspector.Inspection inspection = SpellProgramInspector.inspect(
									fixture.document(), CompileContext.of(VoiceSorcery.serverConfig()), WandTier.APPRENTICE);
							String text = "validate " + name + " valid=" + inspection.valid()
									+ " errors=" + inspection.errors().stream()
									.map(error -> error.code().code()).toList();
							if (inspection.valid()) {
								context.getSource().sendSuccess(() -> Component.literal(text), false);
								return 1;
							}
							context.getSource().sendFailure(Component.literal(text));
							return 0;
						})))
				.then(Commands.literal("cast")
						.then(Commands.argument("fixture", StringArgumentType.word())
								.executes(context -> debugProgramCast(context.getSource(), StringArgumentType.getString(context, "fixture"), null))
								.then(Commands.argument("tier", StringArgumentType.word()).executes(context ->
										debugProgramCast(context.getSource(),
												StringArgumentType.getString(context, "fixture"),
												StringArgumentType.getString(context, "tier"))))));
	}

	private static int debugProgramCast(CommandSourceStack source, String name, String tierName) {
		if (!debugEnabled(source)) {
			return 0;
		}
		ProgramFixtures.Fixture fixture = ProgramFixtures.findValid(name).orElse(null);
		if (fixture == null) {
			source.sendFailure(Component.literal("Unknown valid program fixture: " + name));
			return 0;
		}
		WandTier tier = WandTier.APPRENTICE;
		if (tierName != null) {
			if (tierName.equalsIgnoreCase("adept")) {
				tier = WandTier.ADEPT;
			} else if (tierName.equalsIgnoreCase("masters")) {
				tier = WandTier.MASTERS;
			} else if (!tierName.equalsIgnoreCase("apprentice")) {
				source.sendFailure(Component.literal("Unknown wand tier: " + tierName));
				return 0;
			}
		}
		ServerPlayer player;
		try {
			player = source.getPlayerOrException();
		} catch (Exception exception) {
			source.sendFailure(Component.literal("Program cast requires a player source"));
			return 0;
		}
		ServerConfig config = VoiceSorcery.serverConfig();
		var result = SpellCompiler.compile(fixture.document(), new CompileContext(config.toBalanceDefaults(), config, null));
		if (!result.success()) {
			source.sendFailure(Component.literal("Program validation failed: " + result.errors()));
			return 0;
		}
		CompiledSpell compiled = result.orThrow();
		CastInstanceService instances = VoiceSorcery.castService().instances();
		var instance = instances.start(player, compiled, tier, null, null);
		if (instance == null) {
			source.sendFailure(Component.literal("Program cast rejected (caps, health toll, or caster invalid)"));
			return 0;
		}
		String text = "Program cast " + name + " castId=" + instance.castId()
				+ " weight=" + compiled.costPlan().weight()
				+ " aether=" + compiled.costPlan().aetherCost()
				+ " channel=" + compiled.costPlan().channelTicks()
				+ " cooldown=" + compiled.costPlan().cooldownTicks()
				+ " toll=" + compiled.costPlan().healthToll()
				+ " activeInstances=" + instances.activeCastInstanceCount()
				+ " anchors=" + instances.activePersistentEmitterCount()
				+ " triggers=" + instances.activeTriggerCount()
				+ " tasks=" + instances.pendingProgramTaskCount();
		source.sendSuccess(() -> Component.literal(text), false);
		return 1;
	}

	private static com.mojang.brigadier.builder.LiteralArgumentBuilder<CommandSourceStack> stressCommand() {
		return Commands.literal("stress")
				.executes(context -> dev.voicesorcery.debug.CastStressTest.start(context.getSource(), 30, 8))
				.then(Commands.literal("status").executes(context ->
						dev.voicesorcery.debug.CastStressTest.status(context.getSource())))
				.then(Commands.argument("seconds", IntegerArgumentType.integer(5, 900))
						.then(Commands.argument("casters", IntegerArgumentType.integer(1, 16))
								.executes(context -> dev.voicesorcery.debug.CastStressTest.start(
										context.getSource(),
										IntegerArgumentType.getInteger(context, "seconds"),
										IntegerArgumentType.getInteger(context, "casters")))
								.then(Commands.argument("scenario", StringArgumentType.word())
										.executes(context -> dev.voicesorcery.debug.CastStressTest.start(
												context.getSource(),
												IntegerArgumentType.getInteger(context, "seconds"),
												IntegerArgumentType.getInteger(context, "casters"),
												StringArgumentType.getString(context, "scenario"))))));
	}

	private static boolean debugEnabled(CommandSourceStack source) {
		if (!VoiceSorcery.serverConfig().debugCommandsEnabled) {
			source.sendFailure(Component.literal("VoiceSorcery debug commands are disabled in server config"));
			return false;
		}
		return true;
	}

	private static Identifier parseId(String raw) {
		if (raw.contains(":")) {
			return Identifier.parse(raw);
		}
		return VoiceSorcery.id(raw);
	}

	private static UUID parseUuid(com.mojang.brigadier.context.CommandContext<CommandSourceStack> context, String argument) {
		String raw = StringArgumentType.getString(context, argument);
		if (raw.equals("cantrip")) {
			return PlayerProgress.CANTRIP_PAGE_ID;
		}
		try {
			return UUID.fromString(raw);
		} catch (IllegalArgumentException exception) {
			context.getSource().sendFailure(Component.literal("Invalid page UUID: " + raw));
			return null;
		}
	}

	private static int report(CommandSourceStack source, ProgressionService.Result result, String action) {
		String text = action + " success=" + result.success()
				+ " reason=" + result.reason()
				+ (result.detail() == null || result.detail().isEmpty() ? "" : " detail=" + result.detail())
				+ (result.page() == null ? "" : " page=" + result.page().id()
				+ " blueprint=" + BlueprintCodec.encode(result.page().blueprint()));
		if (result.success()) {
			source.sendSuccess(() -> Component.literal(text), false);
			return 1;
		}
		source.sendFailure(Component.literal(text));
		return 0;
	}

	private static void kit(ServerPlayer player) {
		List<ItemStack> stacks = List.of(
				new ItemStack(Items.PAPER, 16),
				new ItemStack(Items.POWDER_SNOW_BUCKET, 1),
				new ItemStack(Items.LAPIS_LAZULI, 4),
				new ItemStack(Items.SLIME_BALL, 2),
				new ItemStack(Items.AMETHYST_SHARD, 5),
				new ItemStack(Items.ENDER_PEARL, 2),
				new ItemStack(Items.PHANTOM_MEMBRANE, 2),
				new ItemStack(Items.LIGHTNING_ROD, 1),
				new ItemStack(Items.FLINT, 2),
				new ItemStack(Items.GOLD_INGOT, 2),
				new ItemStack(Items.LAPIS_BLOCK, 1),
				new ItemStack(Items.AMETHYST_CLUSTER, 1),
				new ItemStack(Items.SPYGLASS, 1),
				new ItemStack(Items.PRISMARINE_CRYSTALS, 2),
				new ItemStack(Items.WIND_CHARGE, 1),
				new ItemStack(Items.FEATHER, 2),
				new ItemStack(Items.IRON_INGOT, 4),
				new ItemStack(Items.GUNPOWDER, 4),
				new ItemStack(Items.IRON_CHAIN, 1),
				new ItemStack(Items.ARROW, 2),
				new ItemStack(Items.FIRE_CHARGE, 1)
		);
		for (ItemStack stack : stacks) {
			if (!player.getInventory().add(stack)) {
				player.drop(stack, false);
			}
		}
	}

	private static int createPage(CommandSourceStack source, ServerPlayer player, Blueprint blueprint, boolean cantrip) {
		ServerConfig config = VoiceSorcery.serverConfig();
		BalanceDefaults balance = config.toBalanceDefaults();
		BlueprintValidator validator = new BlueprintValidator(balance, config.caps.maxModifiersPerBlueprint);
		BlueprintValidator.Result result = cantrip
				? validator.validateCantrip(blueprint)
				: validator.validate(blueprint, BlueprintValidator.ValidationContext.allWords(null));
		if (!result.valid()) {
			source.sendFailure(Component.literal("Invalid blueprint: " + result.errors()));
			return 0;
		}
		GrimoirePage page = ProgressionService.debugCreatePage(player, result.canonical(), true, cantrip, null);
		if (page == null) {
			source.sendFailure(Component.literal("Could not create page (is progress blocked?)"));
			return 0;
		}
		CostModel.Preview preview = new CostModel(balance).preview(page.effectiveBlueprint());
		source.sendSuccess(() -> Component.literal(
				"Page " + page.id()
						+ " blueprint=" + BlueprintCodec.encode(page.effectiveBlueprint())
						+ " weight=" + preview.weight()
						+ " aether=" + preview.aetherCost()
						+ " channel=" + preview.channelTicks()
						+ " cooldown=" + preview.cooldownTicks()), false);
		return 1;
	}

	private static int state(CommandSourceStack source) {
		if (!debugEnabled(source)) {
			return 0;
		}
		try {
			ServerPlayer player = source.getPlayerOrException();
			CastService service = VoiceSorcery.castService();
			PlayerProgress data = ProgressionService.progress(player);
			StringBuilder builder = new StringBuilder();
			builder.append("VoiceSorcery state: schema=").append(data.schemaVersion())
					.append(" blocked=").append(data.isBlocked())
					.append(" firstAttunement=").append(data.firstAttunementComplete())
					.append(" cantrip=").append(data.cantripEnrolled())
					.append(" knownWords=").append(data.knownWords().size())
					.append(" aether=").append(data.aether())
					.append(" active=").append(service.activeSessionCount())
					.append(" projectiles=").append(service.liveProjectileCount(player.getUUID()))
					.append(" pages=").append(data.pages().size())
					.append(" codex=").append(data.codex().size())
					.append(" attuned=").append(data.attunedOrder().size())
					.append(" lastCastTick=").append(data.lastCastActivityTick());
			service.activeSession(player).ifPresent(session -> builder
					.append(" session=").append(session.sessionId())
					.append(" sessionPage=").append(session.pageId())
					.append(" endTick=").append(session.endGameTick())
					.append(" delayTicks=").append(session.delayAddedTicks()));
			service.lastOutcome(player).ifPresent(outcome -> builder
					.append(" lastOutcome=").append(outcome.state())
					.append(" lastReason=").append(outcome.reason())
					.append(" lastPage=").append(outcome.pageId())
					.append(" lastAetherCost=").append(outcome.aetherCost())
					.append(" lastCooldown=").append(outcome.cooldownTicks()));
			source.sendSuccess(() -> Component.literal(builder.toString()), false);
			return 1;
		} catch (Exception exception) {
			source.sendFailure(Component.literal("State requires a player source: " + exception.getMessage()));
			return 0;
		}
	}

	private static int pages(CommandSourceStack source) {
		if (!debugEnabled(source)) {
			return 0;
		}
		try {
			ServerPlayer player = source.getPlayerOrException();
			PlayerProgress data = ProgressionService.progress(player);
			long now = player.level().getGameTime();
			BalanceDefaults balance = VoiceSorcery.serverConfig().toBalanceDefaults();
			CostModel model = new CostModel(balance);
			WandTier tier = ModItems.tierOf(player.getMainHandItem()).orElse(WandTier.APPRENTICE);
			int activeCap = balance.caps(tier).attunedPages();
			if (data.pages().isEmpty()) {
				source.sendSuccess(() -> Component.literal("No pages"), false);
				return 1;
			}
			for (GrimoirePage page : data.pages().values()) {
				CostModel.Preview preview = model.preview(page.effectiveBlueprint());
				long cooldownLeft = Math.max(0L, data.cooldownEnd(page.id()) - now);
				StringBuilder builder = new StringBuilder();
				builder.append("Page ").append(page.id())
						.append(" name=").append(page.displayName())
						.append(" attuned=").append(data.isAttuned(page.id()))
						.append(" active=").append(data.isAttunedActive(page.id(), activeCap))
						.append(" rank=").append(page.rank())
						.append(" weight=").append(preview.weight())
						.append(" aether=").append(preview.aetherCost())
						.append(" cooldownLeft=").append(cooldownLeft)
						.append(" mutation=").append(page.mutation() == null ? "-" : page.mutation())
						.append(" trials=");
				for (Identifier trialId : page.trials()) {
					builder.append(trialId.getPath())
							.append(page.isTrialCompleted(trialId) ? "+" : "-").append(',');
				}
				builder.append(" blueprint=").append(BlueprintCodec.encode(page.blueprint()))
						.append(" effective=").append(BlueprintCodec.encode(page.effectiveBlueprint()))
						.append(" signature=").append(page.signature());
				source.sendSuccess(() -> Component.literal(builder.toString()), false);
			}
			return 1;
		} catch (Exception exception) {
			source.sendFailure(Component.literal("Pages requires a player source: " + exception.getMessage()));
			return 0;
		}
	}

	private static int codex(CommandSourceStack source) {
		if (!debugEnabled(source)) {
			return 0;
		}
		try {
			ServerPlayer player = source.getPlayerOrException();
			PlayerProgress data = ProgressionService.progress(player);
			if (data.codex().isEmpty()) {
				source.sendSuccess(() -> Component.literal("Codex empty"), false);
				return 1;
			}
			for (CodexEntry entry : data.codex().values()) {
				source.sendSuccess(() -> Component.literal(
						"Codex " + entry.signature()
								+ " inscriptions=" + entry.inscriptionCount()
								+ " firstForgedAt=" + entry.firstForgedAt()
								+ " blueprint=" + BlueprintCodec.encode(entry.blueprint())), false);
			}
			return 1;
		} catch (Exception exception) {
			source.sendFailure(Component.literal("Codex requires a player source: " + exception.getMessage()));
			return 0;
		}
	}
}
