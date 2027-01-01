package anima.manager;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.HashSet;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import net.minecraft.SharedConstants;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.PackLocationInfo;
import net.minecraft.server.packs.PackResources;
import net.minecraft.server.packs.PackType;
import net.minecraft.server.packs.metadata.MetadataSectionSerializer;
import net.minecraft.server.packs.metadata.pack.PackMetadataSection;
import net.minecraft.server.packs.repository.PackSource;
import net.minecraft.server.packs.resources.IoSupplier;

/**
 * A virtual resource pack that synthesizes {@code .png.mcmeta} files for every registered
 * in-world sprite animation. It is pushed to the top of the client resource stack, so the
 * animation metadata wins over lower-priority packs and is consumed by the vanilla atlas
 * pipeline (and therefore Sodium/Iris as well).
 */
public final class VirtualAnimationPack implements PackResources {
	private static final PackLocationInfo LOCATION = new PackLocationInfo(
		"anima:virtual",
		Component.translatable("anima.pack.title"),
		PackSource.BUILT_IN,
		Optional.empty());

	/** 运行期注册的任意虚拟客户端资源（例如导入的音效 .ogg）；key = 完整资源 Identifier。 */
	private static final Map<ResourceLocation, byte[]> VIRTUAL_RESOURCES = new java.util.concurrent.ConcurrentHashMap<>();

	/** 注册/替换一个虚拟资源。 */
	public static void putVirtualResource(ResourceLocation location, byte[] data) {
		if (location == null || data == null) {
			return;
		}
		VIRTUAL_RESOURCES.put(location, data);
	}

	/** 移除一个虚拟资源。 */
	public static void removeVirtualResource(ResourceLocation location) {
		if (location != null) {
			VIRTUAL_RESOURCES.remove(location);
		}
	}

	/** 清空全部虚拟资源。 */
	public static void clearVirtualResources() {
		VIRTUAL_RESOURCES.clear();
	}

	private final AnimatedTextureManager manager;

	public VirtualAnimationPack(AnimatedTextureManager manager) {
		this.manager = manager;
	}

	@Override
	public IoSupplier<InputStream> getRootResource(String... elements) {
		return null;
	}

	@Override
	public IoSupplier<InputStream> getResource(PackType packType, ResourceLocation location) {
		if (packType != PackType.CLIENT_RESOURCES) {
			return null;
		}
		byte[] virtual = VIRTUAL_RESOURCES.get(location);
		if (virtual != null) {
			return () -> new ByteArrayInputStream(virtual);
		}
		ResourceLocation sprite = animationMetaToSprite(location);
		if (sprite == null) {
			return null;
		}
		WorldSpriteAnimationSpec spec = manager.worldSprite(sprite);
		if (spec == null) {
			return null;
		}
		byte[] bytes = spec.toMcmetaJson().toString().getBytes(StandardCharsets.UTF_8);
		return () -> new ByteArrayInputStream(bytes);
	}

	@Override
	public void listResources(PackType packType, String namespace, String path, ResourceOutput resourceOutput) {
		if (packType != PackType.CLIENT_RESOURCES) {
			return;
		}
		for (Map.Entry<ResourceLocation, byte[]> entry : VIRTUAL_RESOURCES.entrySet()) {
			ResourceLocation location = entry.getKey();
			if (!location.getNamespace().equals(namespace)) {
				continue;
			}
			if (path.isEmpty() || location.getPath().startsWith(path + "/")) {
				byte[] bytes = entry.getValue();
				resourceOutput.accept(location, () -> new ByteArrayInputStream(bytes));
			}
		}
		if (!"textures".equals(path)) {
			return;
		}
		for (Map.Entry<ResourceLocation, WorldSpriteAnimationSpec> entry : manager.worldSprites().entrySet()) {
			ResourceLocation sprite = entry.getKey();
			if (!sprite.getNamespace().equals(namespace)) {
				continue;
			}
			byte[] bytes = entry.getValue().toMcmetaJson().toString().getBytes(StandardCharsets.UTF_8);
			resourceOutput.accept(animationMetaLocation(sprite), () -> new ByteArrayInputStream(bytes));
		}
	}

	@Override
	public Set<String> getNamespaces(PackType packType) {
		if (packType != PackType.CLIENT_RESOURCES) {
			return Set.of();
		}
		Set<String> namespaces = new HashSet<>();
		for (ResourceLocation sprite : manager.worldSprites().keySet()) {
			namespaces.add(sprite.getNamespace());
		}
		for (ResourceLocation location : VIRTUAL_RESOURCES.keySet()) {
			namespaces.add(location.getNamespace());
		}
		return namespaces;
	}

	@Override
	public <T> T getMetadataSection(MetadataSectionSerializer<T> serializer) throws IOException {
		if (serializer == PackMetadataSection.TYPE) {
			return (T) new PackMetadataSection(
				Component.translatable("anima.pack.title"),
				SharedConstants.RESOURCE_PACK_FORMAT,
				Optional.empty());
		}
		return null;
	}

	@Override
	public PackLocationInfo location() {
		return LOCATION;
	}

	@Override
	public void close() {
	}

	/** {@code <ns>:<path>} → {@code <ns>:textures/<path>.png.mcmeta}. */
	public static ResourceLocation animationMetaLocation(ResourceLocation sprite) {
		return ResourceLocation.fromNamespaceAndPath(sprite.getNamespace(),
			"textures/" + sprite.getPath() + ".png.mcmeta");
	}

	/** {@code <ns>:textures/<path>.png.mcmeta} → {@code <ns>:<path>}, or {@code null}. */
	public static ResourceLocation animationMetaToSprite(ResourceLocation meta) {
		String path = meta.getPath();
		if (!path.startsWith("textures/") || !path.endsWith(".png.mcmeta")) {
			return null;
		}
		String spritePath = path.substring("textures/".length(), path.length() - ".png.mcmeta".length());
		return ResourceLocation.fromNamespaceAndPath(meta.getNamespace(), spritePath);
	}
}
