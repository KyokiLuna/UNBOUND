package dev.kyoki.unbound.worldgen;

import static org.lwjgl.vulkan.VK10.*;
import static org.lwjgl.vulkan.VK11.vkGetPhysicalDeviceProperties2;
import static org.lwjgl.vulkan.VK12.VK_API_VERSION_1_2;

import dev.kyoki.unbound.Unbound;
import dev.kyoki.unbound.spatial.VerticalTerrain;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.List;
import net.minecraft.util.math.ChunkPos;
import org.lwjgl.PointerBuffer;
import org.lwjgl.system.MemoryStack;
import org.lwjgl.system.MemoryUtil;
import org.lwjgl.vulkan.*;

/** Headless device and queue owned by the terrain compute worker, independent of the client renderer. */
final class GpuTerrainDevice implements AutoCloseable {
    private static final int HEADER_BYTES = 32 + 27 * Long.BYTES;
    private static final int COMPONENTS = 6;
    private static final int WORKGROUP_SIZE = 64;
    private VkInstance instance;
    private VkPhysicalDevice physical;
    private VkDevice device;
    private VkQueue queue;
    private long layout, pipelineLayout, pipeline, nativePipeline, descriptors, pool;
    private long maxStorageBytes, maxGroupsX, maxGroupsY;
    private boolean nativePrecision, nativePipelineRejected;
    private final Slot[] slots = {new Slot(), new Slot()};

    private static final class Slot {
        private VkCommandBuffer command;
        private long descriptor, fence, buffer, memory;
        private ByteBuffer mapped;
        private Object inFlight;
    }

    /** A result is readable only after this submission's fence signals. */
    static final class Submission {
        private final Slot slot;
        private final int stride;
        private final int[] points;
        private Submission(Slot slot, int stride, int[] points) {
            this.slot = slot;
            this.stride = stride;
            this.points = points;
        }
    }

    static final class NativeSubmission {
        private final Slot slot;
        private final NativeBaseNoiseHost.Job job;
        private NativeSubmission(Slot slot, NativeBaseNoiseHost.Job job) {
            this.slot = slot;
            this.job = job;
        }
    }
    private String name;

    static GpuTerrainDevice open() throws IOException {
        var result = new GpuTerrainDevice();
        try {
            result.initialize();
            return result;
        } catch (IOException | RuntimeException | Error failure) {
            result.close();
            throw failure;
        }
    }

    String name() { return name; }

    private void initialize() throws IOException {
        try (var stack = MemoryStack.stackPush()) {
            var application = VkApplicationInfo.calloc(stack).sType$Default().apiVersion(VK_API_VERSION_1_2)
                    .pApplicationName(stack.UTF8("UNBOUND terrain"));
            var instanceInfo = VkInstanceCreateInfo.calloc(stack).sType$Default().pApplicationInfo(application);
            var pointer = stack.mallocPointer(1);
            check(vkCreateInstance(instanceInfo, null, pointer), "create terrain instance");
            instance = new VkInstance(pointer.get(0), instanceInfo);
            int family = selectDevice(stack);
            var queueInfo = VkDeviceQueueCreateInfo.calloc(1, stack);
            queueInfo.get(0).sType$Default().queueFamilyIndex(family).pQueuePriorities(stack.floats(0.25f));
            var features = VkPhysicalDeviceFeatures.calloc(stack).shaderInt64(true).shaderFloat64(true);
            var deviceInfo = VkDeviceCreateInfo.calloc(stack).sType$Default().pQueueCreateInfos(queueInfo).pEnabledFeatures(features);
            check(vkCreateDevice(physical, deviceInfo, null, pointer), "create terrain device");
            device = new VkDevice(pointer.get(0), physical, deviceInfo);
            vkGetDeviceQueue(device, family, 0, pointer);
            queue = new VkQueue(pointer.get(0), device);
            makeLayout(stack);
            pipeline = makePipeline(stack, "vertical_terrain");

            var out = stack.mallocLong(1);
            var sizes = VkDescriptorPoolSize.calloc(1, stack);
            sizes.get(0).type(VK_DESCRIPTOR_TYPE_STORAGE_BUFFER).descriptorCount(slots.length);
            var descriptorsInfo = VkDescriptorPoolCreateInfo.calloc(stack).sType$Default().maxSets(slots.length).pPoolSizes(sizes);
            check(vkCreateDescriptorPool(device, descriptorsInfo, null, out), "create terrain descriptor pool");
            descriptors = out.get(0);

            var poolInfo = VkCommandPoolCreateInfo.calloc(stack).sType$Default().queueFamilyIndex(family)
                    .flags(VK_COMMAND_POOL_CREATE_RESET_COMMAND_BUFFER_BIT);
            check(vkCreateCommandPool(device, poolInfo, null, out), "create terrain command pool");
            pool = out.get(0);
            var commandInfo = VkCommandBufferAllocateInfo.calloc(stack).sType$Default().commandPool(pool)
                    .level(VK_COMMAND_BUFFER_LEVEL_PRIMARY).commandBufferCount(1);
            var setInfo = VkDescriptorSetAllocateInfo.calloc(stack).sType$Default().descriptorPool(descriptors).pSetLayouts(stack.longs(layout));
            var fenceInfo = VkFenceCreateInfo.calloc(stack).sType$Default();
            for (Slot slot : slots) {
                check(vkAllocateDescriptorSets(device, setInfo, out), "allocate terrain descriptor");
                slot.descriptor = out.get(0);
                check(vkAllocateCommandBuffers(device, commandInfo, pointer), "allocate terrain command buffer");
                slot.command = new VkCommandBuffer(pointer.get(0), device);
                check(vkCreateFence(device, fenceInfo, null, out), "create terrain completion fence");
                slot.fence = out.get(0);
            }
        }
    }

    private int selectDevice(MemoryStack stack) {
        var count = stack.mallocInt(1);
        check(vkEnumeratePhysicalDevices(instance, count, null), "enumerate terrain devices");
        PointerBuffer devices = stack.mallocPointer(count.get(0));
        check(vkEnumeratePhysicalDevices(instance, count, devices), "read terrain devices");
        for (int i = 0; i < count.get(0); i++) {
            var candidate = new VkPhysicalDevice(devices.get(i), instance);
            try (var candidateStack = MemoryStack.stackPush()) {
                var precision = VkPhysicalDeviceFloatControlsProperties.calloc(candidateStack).sType$Default();
                var properties = VkPhysicalDeviceProperties2.calloc(candidateStack).sType$Default().pNext(precision.address());
                vkGetPhysicalDeviceProperties2(candidate, properties);
                var details = properties.properties();
                int type = details.deviceType();
                if ((type != VK_PHYSICAL_DEVICE_TYPE_DISCRETE_GPU && type != VK_PHYSICAL_DEVICE_TYPE_INTEGRATED_GPU)
                        || details.apiVersion() < VK_API_VERSION_1_2 || !precision.shaderRoundingModeRTEFloat64()
                        || !precision.shaderSignedZeroInfNanPreserveFloat64()) continue;
                var features = VkPhysicalDeviceFeatures.calloc(candidateStack);
                vkGetPhysicalDeviceFeatures(candidate, features);
                if (!features.shaderInt64() || !features.shaderFloat64()) continue;
                var familyCount = candidateStack.mallocInt(1);
                vkGetPhysicalDeviceQueueFamilyProperties(candidate, familyCount, null);
                var families = VkQueueFamilyProperties.calloc(familyCount.get(0), candidateStack);
                vkGetPhysicalDeviceQueueFamilyProperties(candidate, familyCount, families);
                for (int family = 0; family < families.capacity(); family++) {
                    if ((families.get(family).queueFlags() & VK_QUEUE_COMPUTE_BIT) == 0) continue;
                    physical = candidate;
                    name = details.deviceNameString();
                    maxStorageBytes = Integer.toUnsignedLong(details.limits().maxStorageBufferRange());
                    maxGroupsX = Integer.toUnsignedLong(details.limits().maxComputeWorkGroupCount(0));
                    maxGroupsY = Integer.toUnsignedLong(details.limits().maxComputeWorkGroupCount(1));
                    nativePrecision = precision.shaderDenormPreserveFloat64();
                    return family;
                }
            }
        }
        throw new IllegalStateException("No physical Vulkan GPU supports exact 64-bit terrain compute");
    }

    private void makeLayout(MemoryStack stack) {
        var out = stack.mallocLong(1);
        var bindings = VkDescriptorSetLayoutBinding.calloc(1, stack);
        bindings.get(0).binding(0).descriptorType(VK_DESCRIPTOR_TYPE_STORAGE_BUFFER).descriptorCount(1).stageFlags(VK_SHADER_STAGE_COMPUTE_BIT);
        var layoutInfo = VkDescriptorSetLayoutCreateInfo.calloc(stack).sType$Default().pBindings(bindings);
        check(vkCreateDescriptorSetLayout(device, layoutInfo, null, out), "create terrain descriptor layout");
        layout = out.get(0);
        var pipelineLayoutInfo = VkPipelineLayoutCreateInfo.calloc(stack).sType$Default().pSetLayouts(stack.longs(layout));
        check(vkCreatePipelineLayout(device, pipelineLayoutInfo, null, out), "create terrain pipeline layout");
        pipelineLayout = out.get(0);
    }

    private long makePipeline(MemoryStack stack, String resourceName) throws IOException {
        var out = stack.mallocLong(1);
        byte[] spirv;
        try (var resource = GpuTerrainDevice.class.getResourceAsStream("/assets/unbound/shaders/compute/" + resourceName + ".spv")) {
            if (resource == null) throw new IOException("Missing terrain SPIR-V: " + resourceName);
            spirv = resource.readAllBytes();
        }
        var code = MemoryUtil.memAlloc(spirv.length);
        try {
            code.put(spirv).flip();
            var shaderInfo = VkShaderModuleCreateInfo.calloc(stack).sType$Default().pCode(code);
            check(vkCreateShaderModule(device, shaderInfo, null, out), "load terrain shader");
        } finally { MemoryUtil.memFree(code); }
        long shader = out.get(0);
        try {
            var pipelineInfo = VkComputePipelineCreateInfo.calloc(1, stack);
            pipelineInfo.get(0).sType$Default().layout(pipelineLayout).stage(stage -> stage.sType$Default()
                    .stage(VK_SHADER_STAGE_COMPUTE_BIT).module(shader).pName(stack.UTF8("main")));
            check(vkCreateComputePipelines(device, VK_NULL_HANDLE, pipelineInfo, null, out), "create terrain compute pipeline");
            return out.get(0);
        } finally { vkDestroyShaderModule(device, shader, null); }
    }

    /** Optional binary64 mode. A rejected native pipeline leaves the vertical terrain pipeline usable. */
    boolean supportsNativeBaseNoise() {
        if (!nativePrecision || nativePipelineRejected) return false;
        if (nativePipeline != VK_NULL_HANDLE) return true;
        try (var stack = MemoryStack.stackPush()) {
            nativePipeline = makePipeline(stack, "native_base_noise");
            return true;
        } catch (IOException | RuntimeException failure) {
            nativePipelineRejected = true;
            Unbound.LOGGER.warn("GPU native noise pipeline unavailable, using Java native noise: {}", failure.toString());
            return false;
        }
    }

    NativeBaseNoiseHost.Job prepareNative(NativeBaseNoiseHost.Tables tables, GenerationContext context,
                                         ChunkPos source) {
        return NativeBaseNoiseHost.prepare(tables, context, source, maxStorageBytes, maxGroupsX, maxGroupsY);
    }

    private Slot freeSlot() {
        for (Slot slot : slots) if (slot.inFlight == null) return slot;
        throw new IllegalStateException("Both terrain staging buffers are in flight");
    }

    Submission submit(List<VerticalTerrain.Grid> grids) {
        Slot free = freeSlot();
        int[] points = grids.stream().mapToInt(VerticalTerrain.Grid::points).toArray();
        int largest = java.util.Arrays.stream(points).max().orElseThrow();
        int stride = Math.addExact(HEADER_BYTES, Math.multiplyExact(largest, COMPONENTS * Double.BYTES));
        int bytes = Math.addExact(Long.BYTES, Math.multiplyExact(stride, grids.size()));
        try (var stack = MemoryStack.stackPush()) {
            ensureBuffer(free, bytes, stack);
            ByteBuffer mapped = free.mapped;
            mapped.putLong(0, stride / Long.BYTES);
            for (int i = 0; i < grids.size(); i++) {
                var grid = grids.get(i);
                int base = Long.BYTES + i * stride;
                mapped.putLong(base, packed(grid.x(), grid.y()));
                mapped.putLong(base + 8, packed(grid.z(), grid.firstRow()));
                mapped.putLong(base + 16, grid.rows());
                mapped.putLong(base + 24, packed(grid.rowsBeforeGap(), grid.gapRows()));
                for (int seed = 0; seed < grid.seedCount(); seed++) mapped.putLong(base + 32 + seed * Long.BYTES, grid.seed(seed));
            }
            dispatch(free, pipeline, (largest + WORKGROUP_SIZE - 1) / WORKGROUP_SIZE, grids.size(), stack);
        }
        var submission = new Submission(free, stride, points);
        free.inFlight = submission;
        return submission;
    }

    NativeSubmission submitNative(NativeBaseNoiseHost.Job job) {
        if (!supportsNativeBaseNoise()) throw new IllegalStateException("GPU native noise pipeline is unavailable");
        Slot free = freeSlot();
        try (var stack = MemoryStack.stackPush()) {
            ensureBuffer(free, job.bytes(), stack);
            job.pack(free.mapped);
            dispatch(free, nativePipeline, job.groupsX(), job.groupsY(), stack);
        }
        var submission = new NativeSubmission(free, job);
        free.inFlight = submission;
        return submission;
    }

    private void dispatch(Slot slot, long selectedPipeline, int groupsX, int groupsY, MemoryStack stack) {
        VkCommandBuffer command = slot.command;
        check(vkResetCommandBuffer(command, 0), "reset terrain commands");
        check(vkBeginCommandBuffer(command, VkCommandBufferBeginInfo.calloc(stack).sType$Default()
                .flags(VK_COMMAND_BUFFER_USAGE_ONE_TIME_SUBMIT_BIT)), "begin terrain commands");
        vkCmdBindPipeline(command, VK_PIPELINE_BIND_POINT_COMPUTE, selectedPipeline);
        vkCmdBindDescriptorSets(command, VK_PIPELINE_BIND_POINT_COMPUTE, pipelineLayout, 0, stack.longs(slot.descriptor), null);
        vkCmdDispatch(command, groupsX, groupsY, 1);
        var barrier = VkMemoryBarrier.calloc(1, stack);
        barrier.get(0).sType$Default().srcAccessMask(VK_ACCESS_SHADER_WRITE_BIT).dstAccessMask(VK_ACCESS_HOST_READ_BIT);
        vkCmdPipelineBarrier(command, VK_PIPELINE_STAGE_COMPUTE_SHADER_BIT, VK_PIPELINE_STAGE_HOST_BIT, 0, barrier, null, null);
        check(vkEndCommandBuffer(command), "finish terrain commands");
        check(vkResetFences(device, slot.fence), "reset terrain completion fence");
        var submit = VkSubmitInfo.calloc(stack).sType$Default().pCommandBuffers(stack.pointers(command.address()));
        check(vkQueueSubmit(queue, submit, slot.fence), "submit terrain shader");
    }

    VerticalTerrain.Sample[][] collect(Submission submission) {
        Slot slot = submission.slot;
        awaitFence(slot, submission);
        var output = new VerticalTerrain.Sample[submission.points.length][];
        var computed = slot.mapped.asDoubleBuffer();
        for (int grid = 0; grid < output.length; grid++) {
            var values = output[grid] = new VerticalTerrain.Sample[submission.points[grid]];
            int first = (Long.BYTES + grid * submission.stride + HEADER_BYTES) / Double.BYTES;
            for (int i = 0; i < values.length; i++) {
                int offset = first + i * COMPONENTS;
                values[i] = VerticalTerrain.normalize(computed.get(offset), computed.get(offset + 1), computed.get(offset + 2),
                        computed.get(offset + 3), computed.get(offset + 4), computed.get(offset + 5));
            }
        }
        slot.inFlight = null;
        return output;
    }

    NativeBaseNoiseHost.Grid collectNative(NativeSubmission submission) {
        Slot slot = submission.slot;
        awaitFence(slot, submission);
        try { return submission.job.collect(slot.mapped); }
        finally { slot.inFlight = null; }
    }

    private void awaitFence(Slot slot, Object submission) {
        if (slot.inFlight != submission || slot != slots[0] && slot != slots[1])
            throw new IllegalStateException("Terrain submission does not belong to a live staging buffer");
        // The consumer can abandon a result, but only a signaled fence releases a slot for reuse.
        long deadline = java.util.concurrent.TimeUnit.SECONDS.toNanos(5);
        check(vkWaitForFences(device, slot.fence, true, deadline), "wait for terrain shader");
    }

    private static long packed(int low, int high) {
        return Integer.toUnsignedLong(low) | (long)high << 32;
    }

    private void ensureBuffer(Slot slot, int bytes, MemoryStack stack) {
        if (bytes > maxStorageBytes) throw new IllegalArgumentException("Terrain staging exceeds the device storage range");
        if (slot.mapped != null && slot.mapped.capacity() >= bytes) return;
        releaseBuffer(slot);
        var out = stack.mallocLong(1);
        var info = VkBufferCreateInfo.calloc(stack).sType$Default().size(bytes).usage(VK_BUFFER_USAGE_STORAGE_BUFFER_BIT)
                .sharingMode(VK_SHARING_MODE_EXCLUSIVE);
        check(vkCreateBuffer(device, info, null, out), "create terrain buffer");
        slot.buffer = out.get(0);
        var needs = VkMemoryRequirements.calloc(stack);
        vkGetBufferMemoryRequirements(device, slot.buffer, needs);
        var properties = VkPhysicalDeviceMemoryProperties.calloc(stack);
        vkGetPhysicalDeviceMemoryProperties(physical, properties);
        int required = VK_MEMORY_PROPERTY_HOST_VISIBLE_BIT | VK_MEMORY_PROPERTY_HOST_COHERENT_BIT;
        int type;
        for (type = 0; type < properties.memoryTypeCount(); type++) {
            if ((needs.memoryTypeBits() & (1 << type)) != 0 && (properties.memoryTypes(type).propertyFlags() & required) == required) break;
        }
        if (type == properties.memoryTypeCount()) throw new IllegalStateException("GPU has no coherent terrain staging memory");
        var allocation = VkMemoryAllocateInfo.calloc(stack).sType$Default().allocationSize(needs.size()).memoryTypeIndex(type);
        check(vkAllocateMemory(device, allocation, null, out), "allocate terrain buffer");
        slot.memory = out.get(0);
        check(vkBindBufferMemory(device, slot.buffer, slot.memory, 0), "bind terrain buffer");
        var pointer = stack.mallocPointer(1);
        check(vkMapMemory(device, slot.memory, 0, bytes, 0, pointer), "map terrain buffer");
        slot.mapped = MemoryUtil.memByteBuffer(pointer.get(0), bytes).order(ByteOrder.nativeOrder());
        var storage = VkDescriptorBufferInfo.calloc(1, stack);
        storage.get(0).buffer(slot.buffer).offset(0).range(bytes);
        var writes = VkWriteDescriptorSet.calloc(1, stack);
        writes.get(0).sType$Default().dstSet(slot.descriptor).dstBinding(0).descriptorType(VK_DESCRIPTOR_TYPE_STORAGE_BUFFER)
                .descriptorCount(1).pBufferInfo(storage);
        vkUpdateDescriptorSets(device, writes, null);
    }

    private void releaseBuffer(Slot slot) {
        if (slot.mapped != null) vkUnmapMemory(device, slot.memory);
        if (slot.buffer != VK_NULL_HANDLE) vkDestroyBuffer(device, slot.buffer, null);
        if (slot.memory != VK_NULL_HANDLE) vkFreeMemory(device, slot.memory, null);
        slot.mapped = null; slot.buffer = VK_NULL_HANDLE; slot.memory = VK_NULL_HANDLE;
    }

    @Override public void close() {
        if (device != null) {
            vkDeviceWaitIdle(device);
            for (Slot slot : slots) {
                releaseBuffer(slot);
                if (slot.fence != VK_NULL_HANDLE) vkDestroyFence(device, slot.fence, null);
            }
            if (pool != VK_NULL_HANDLE) vkDestroyCommandPool(device, pool, null);
            if (descriptors != VK_NULL_HANDLE) vkDestroyDescriptorPool(device, descriptors, null);
            if (nativePipeline != VK_NULL_HANDLE) vkDestroyPipeline(device, nativePipeline, null);
            if (pipeline != VK_NULL_HANDLE) vkDestroyPipeline(device, pipeline, null);
            if (pipelineLayout != VK_NULL_HANDLE) vkDestroyPipelineLayout(device, pipelineLayout, null);
            if (layout != VK_NULL_HANDLE) vkDestroyDescriptorSetLayout(device, layout, null);
            vkDestroyDevice(device, null);
            device = null;
        }
        if (instance != null) { vkDestroyInstance(instance, null); instance = null; }
    }

    private static void check(int result, String action) {
        if (result != VK_SUCCESS) throw new IllegalStateException("Could not " + action + " (VkResult " + result + ")");
    }
}
